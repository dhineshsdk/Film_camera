package com.s24film.camera;

import android.content.Context;
import java.io.FileDescriptor;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, conservative stream-copy trimmer for this app's AVC/HEVC + optional AAC MP4s. */
final class VideoTrimExporter {
    private static final int MAX_SAMPLE_BYTES = 32 * 1024 * 1024;
    private static final int MAX_SYNCS = 100000;
    interface Progress { void update(int percent); }

    static final class Clip {
        final File source;
        final long length, modified, firstUs, endUs;
        final long[] syncUs;
        final int videoTrack, audioTrack, rotation;
        Clip(File source, long length, long modified, long firstUs, long endUs, long[] syncUs,
             int videoTrack, int audioTrack, int rotation) {
            this.source = source; this.length = length; this.modified = modified;
            this.firstUs = firstUs; this.endUs = endUs; this.syncUs = syncUs;
            this.videoTrack = videoTrack; this.audioTrack = audioTrack; this.rotation = rotation;
        }
        VideoTrimPlan plan(long startOffsetUs, long endOffsetUs) {
            return VideoTrimPlan.snap(firstUs + startOffsetUs, firstUs + endOffsetUs, syncUs, endUs);
        }
        long durationUs() { return endUs - firstUs; }
        void checkSource() throws IOException {
            if (!source.isFile() || source.length() != length || source.lastModified() != modified)
                throw new IOException("Clip changed. Open it again before exporting.");
        }
    }

    static final class Cancelled extends IOException {
        Cancelled() { super("Export cancelled"); }
    }
    private static void checkCancelled(AtomicBoolean cancel) throws Cancelled {
        if (cancel.get() || Thread.currentThread().isInterrupted()) throw new Cancelled();
    }
    private static void checkFlags(int flags) throws IOException {
        if ((flags & (MediaExtractor.SAMPLE_FLAG_ENCRYPTED | MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)) != 0)
            throw new IOException("This clip cannot be copied safely. Use another editor.");
    }

    static Clip inspect(File source, AtomicBoolean cancel) throws IOException {
        if (!source.isFile() || source.length() == 0) throw new IOException("Cannot open clip");
        long length = source.length(), modified = source.lastModified();
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.getAbsolutePath());
            int video = -1, audio = -1, rotation = 0;
            MediaFormat videoFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                checkCancelled(cancel);
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (MediaFormat.MIMETYPE_VIDEO_AVC.equals(mime) || MediaFormat.MIMETYPE_VIDEO_HEVC.equals(mime)) {
                    if (video != -1) throw new IOException("Clips with multiple video tracks need another editor.");
                    video = i; videoFormat = format;
                    if (format.containsKey(MediaFormat.KEY_ROTATION)) rotation = format.getInteger(MediaFormat.KEY_ROTATION);
                } else if (MediaFormat.MIMETYPE_AUDIO_AAC.equals(mime)) {
                    if (audio != -1) throw new IOException("Clips with multiple audio tracks need another editor.");
                    audio = i;
                } else throw new IOException("Use an AVC or HEVC MP4 with optional AAC sound.");
            }
            if (video < 0 || videoFormat == null) throw new IOException("No supported video track");
            if (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270)
                throw new IOException("Unsupported clip orientation");
            extractor.selectTrack(video);
            ArrayList<Long> syncs = new ArrayList<>();
            long first = -1, last = -1, lastStep = 0;
            while (extractor.getSampleTrackIndex() >= 0) {
                checkCancelled(cancel);
                long pts = extractor.getSampleTime();
                checkFlags(extractor.getSampleFlags());
                if (!VideoTrimPlan.follows(last, pts))
                    throw new IOException("This clip has reordered frames. Use another editor to trim it safely.");
                if (first < 0) {
                    first = pts;
                    if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0)
                        throw new IOException("Clip does not start at a playable keyframe");
                }
                if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    if (syncs.size() == MAX_SYNCS) throw new IOException("Clip is too long for this editor");
                    syncs.add(pts);
                }
                if (last >= 0) lastStep = pts - last;
                last = pts;
                if (!extractor.advance()) break;
            }
            if (first < 0 || syncs.isEmpty()) throw new IOException("No playable video samples");
            long duration = videoFormat.containsKey(MediaFormat.KEY_DURATION) ? videoFormat.getLong(MediaFormat.KEY_DURATION) : 0;
            long end = duration > 0 && duration < Long.MAX_VALUE - first ? first + duration : 0;
            if (end <= last) end = last + (lastStep > 0 ? lastStep : 41667);
            if (end <= first) throw new IOException("Cannot read clip duration");
            if (end - first > 24L * 60 * 60 * 1000000)
                throw new IOException("Clips longer than 24 hours need another editor");
            long[] syncUs = new long[syncs.size()];
            for (int i = 0; i < syncUs.length; i++) syncUs[i] = syncs.get(i);
            Clip clip = new Clip(source, length, modified, first, end, syncUs, video, audio, rotation);
            clip.checkSource();
            return clip;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Cannot read this clip", e);
        } finally { extractor.release(); }
    }

    static File export(Context context, Clip clip, VideoTrimPlan plan, AtomicBoolean cancel, Progress progress) throws IOException {
        return export(context, clip, plan, true, cancel, progress);
    }

    static boolean includeAudio(boolean requested, boolean sourceHasAudio, boolean rangeHasAudio) {
        return requested && sourceHasAudio && rangeHasAudio;
    }

    static File export(Context context, Clip clip, VideoTrimPlan plan, boolean keepAudio, AtomicBoolean cancel, Progress progress) throws IOException {
        clip.checkSource();
        checkCancelled(cancel);
        // Reject stale/forged ranges rather than quietly starting between keyframes.
        VideoTrimPlan expected = VideoTrimPlan.snap(plan.startUs, plan.endUs, clip.syncUs, clip.endUs);
        if (expected.startUs != plan.startUs || expected.endUs != plan.endUs)
            throw new IOException("Choose a keyframe range");
        MediaStoreOutput output = null;
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean muxerStarted = false;
        try {
            extractor.setDataSource(clip.source.getAbsolutePath());
            // Select tracks before starting the muxer: empty audio tracks cannot be added later
            // or left unwritten. A video range outside the source audio becomes a silent copy.
            boolean audioSamples = keepAudio && clip.audioTrack >= 0 && hasSamplesInRange(extractor, clip.audioTrack, plan, cancel);
            boolean withAudio = includeAudio(keepAudio, clip.audioTrack >= 0, audioSamples);
            String name = clip.source.getName();
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            File desired = new File(clip.source.getParentFile(), base + "_trim_"
                    + java.util.UUID.randomUUID().toString().substring(0, 12) + ".mp4");
            output = MediaStoreOutput.begin(context, desired, "video/mp4");
            muxer = new MediaMuxer(output.fileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            muxer.setOrientationHint(clip.rotation);
            int[] sourceTracks = withAudio ? new int[]{clip.videoTrack, clip.audioTrack} : new int[]{clip.videoTrack};
            int[] destTracks = new int[sourceTracks.length];
            for (int i = 0; i < sourceTracks.length; i++) {
                // Keep codec config, color standard/transfer/range and HDR static information intact.
                MediaFormat format = new MediaFormat(extractor.getTrackFormat(sourceTracks[i]));
                format.removeKey(MediaFormat.KEY_DURATION);
                format.removeKey(MediaFormat.KEY_ROTATION);
                destTracks[i] = muxer.addTrack(format);
            }
            muxer.start(); muxerStarted = true;
            ByteBuffer buffer = ByteBuffer.allocateDirect(256 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int track = 0; track < sourceTracks.length; track++) {
                checkCancelled(cancel);
                int sourceTrack = sourceTracks[track];
                extractor.selectTrack(sourceTrack);
                extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long trackFirstUs = extractor.getSampleTime();
                extractor.seekTo(plan.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long lastWritten = -1, previousSeen = -1, sampleStep = 0;
                int written = 0;
                while (extractor.getSampleTrackIndex() >= 0) {
                    checkCancelled(cancel);
                    long pts = extractor.getSampleTime();
                    if (pts >= plan.endUs) break;
                    if (!VideoTrimPlan.follows(previousSeen, pts))
                        throw new IOException("Clip timestamps cannot be copied safely");
                    if (previousSeen >= 0) sampleStep = pts - previousSeen;
                    previousSeen = pts;
                    int flags = extractor.getSampleFlags();
                    checkFlags(flags);
                    if (plan.includes(pts)) {
                        if (!VideoTrimPlan.follows(lastWritten, pts)) throw new IOException("Clip timestamps cannot be copied safely");
                        if (sourceTrack == clip.videoTrack && written == 0
                                && (pts != plan.startUs || (flags & MediaExtractor.SAMPLE_FLAG_SYNC) == 0))
                            throw new IOException("Cannot start the copy at this keyframe");
                        long sampleSize = extractor.getSampleSize();
                        if (sampleSize <= 0 || sampleSize > MAX_SAMPLE_BYTES)
                            throw new IOException("Clip contains an unsupported sample size");
                        if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect((int) sampleSize);
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size != sampleSize) throw new IOException("Could not read a complete video sample");
                        info.set(0, size, plan.outputPtsUs(pts),
                                (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                        muxer.writeSampleData(destTracks[track], buffer, info);
                        lastWritten = pts; written++;
                        int percent = (int) Math.min(99, ((long) track * 100
                                + (pts - plan.startUs) * 100 / (plan.endUs - plan.startUs)) / sourceTracks.length);
                        progress.update(percent);
                    }
                    if (!extractor.advance()) break;
                }
                if (written == 0) throw new IOException("The selected range has no playable samples");
                // Keep an audio track that ends early from being stretched to the video boundary.
                long trackEnd = plan.endUs;
                if (sourceTrack == clip.audioTrack) {
                    MediaFormat audioFormat = extractor.getTrackFormat(sourceTrack);
                    long audioDuration = audioFormat.containsKey(MediaFormat.KEY_DURATION)
                            ? audioFormat.getLong(MediaFormat.KEY_DURATION) : 0;
                    long originalEnd = audioDuration > 0 && trackFirstUs >= 0
                            && audioDuration < Long.MAX_VALUE - trackFirstUs ? trackFirstUs + audioDuration : 0;
                    if (originalEnd > lastWritten) trackEnd = Math.min(trackEnd, originalEnd);
                    else if (sampleStep > 0) trackEnd = Math.min(trackEnd, lastWritten + sampleStep);
                }
                info.set(0, 0, trackEnd - plan.startUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                muxer.writeSampleData(destTracks[track], buffer, info);
                extractor.unselectTrack(sourceTrack);
            }
            checkCancelled(cancel);
            muxer.stop(); muxerStarted = false;
            muxer.release(); muxer = null;
            verifyCopy(output.fileDescriptor(), withAudio, plan.endUs - plan.startUs, cancel);
            clip.checkSource();
            checkCancelled(cancel);
            return output.publish();
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("This clip could not be copied safely", e);
        } finally {
            try { extractor.release(); } catch (RuntimeException ignored) { }
            if (muxer != null) {
                if (muxerStarted) try { muxer.stop(); } catch (RuntimeException ignored) { }
                try { muxer.release(); } catch (RuntimeException ignored) { }
            }
            // Release the muxer before closing the owned descriptor/deleting an aborted pending row.
            if (output != null) output.close();
        }
    }

    private static boolean hasSamplesInRange(MediaExtractor extractor, int track, VideoTrimPlan plan,
                                             AtomicBoolean cancel) throws IOException {
        extractor.selectTrack(track);
        try {
            extractor.seekTo(plan.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long previous = -1;
            while (extractor.getSampleTrackIndex() >= 0) {
                checkCancelled(cancel);
                long pts = extractor.getSampleTime();
                if (!VideoTrimPlan.follows(previous, pts)) throw new IOException("Clip timestamps cannot be copied safely");
                if (pts >= plan.endUs) return false;
                if (plan.includes(pts)) {
                    checkFlags(extractor.getSampleFlags());
                    return true;
                }
                previous = pts;
                if (!extractor.advance()) break;
            }
            return false;
        } finally { extractor.unselectTrack(track); }
    }

    private static void verifyCopy(FileDescriptor descriptor, boolean withAudio, long expectedDurationUs,
                                   AtomicBoolean cancel) throws IOException {
        MediaExtractor check = new MediaExtractor();
        try {
            check.setDataSource(descriptor);
            if (check.getTrackCount() != (withAudio ? 2 : 1)) throw new IOException("Export tracks could not be verified");
            boolean foundVideo = false;
            for (int i = 0; i < check.getTrackCount(); i++) {
                checkCancelled(cancel);
                MediaFormat format = check.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                check.selectTrack(i);
                check.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                if (check.getSampleSize() <= 0 || check.getSampleTime() < 0)
                    throw new IOException("Export contains an empty track");
                if (mime != null && mime.startsWith("video/")) {
                    foundVideo = true;
                    if (check.getSampleTime() != 0 || (check.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0)
                        throw new IOException("Export does not begin at a playable keyframe");
                    if (!format.containsKey(MediaFormat.KEY_DURATION)
                            || Math.abs(format.getLong(MediaFormat.KEY_DURATION) - expectedDurationUs) > 100000)
                        throw new IOException("Export duration could not be verified");
                }
                check.unselectTrack(i);
            }
            if (!foundVideo) throw new IOException("Export contains no video");
        } finally { check.release(); }
    }
}
