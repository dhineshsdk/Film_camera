package com.s24film.camera;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.AtomicFile;
import android.util.Log;
import android.util.Range;
import android.util.Size;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Read-only Camera2 advertisements. No stream combinations or operating modes are tested here. */
final class CameraCapabilityReport {
    private static final String TAG = "S24FilmCapabilities";
    private static final int MAX_CAMERAS = 32;
    private static final int MAX_SIZES_PER_FORMAT = 64;
    private static final int MAX_ARRAY_VALUES = 64;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private CameraCapabilityReport() {}

    static void exportAsync(Context context) {
        if (!RUNNING.compareAndSet(false, true)) {
            Log.i(TAG, "Capability export already running");
            return;
        }
        try {
            EXECUTOR.execute(new ExportTask(context.getApplicationContext()));
        } catch (RuntimeException error) {
            RUNNING.set(false);
            Log.e(TAG, "Could not enqueue capability export", error);
        }
    }

    // Named tasks are compatible with the project's explicit class-file packaging.
    static final class ExportTask implements Runnable {
        private final Context context;
        ExportTask(Context context) { this.context = context; }
        @Override public void run() {
            try {
                JSONObject report = collect(context);
                File external = context.getExternalFilesDir(null);
                if (external == null) throw new java.io.IOException("External app files unavailable");
                File directory = new File(external, "diagnostics");
                if (!directory.isDirectory() && !directory.mkdirs()) {
                    throw new java.io.IOException("Could not create diagnostics directory");
                }
                File target = new File(directory, "camera-capabilities-v1.json");
                AtomicFile atomic = new AtomicFile(target);
                FileOutputStream out = null;
                try {
                    out = atomic.startWrite();
                    out.write(report.toString().getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    out.getFD().sync();
                    atomic.finishWrite(out);
                    out = null;
                } finally {
                    if (out != null) atomic.failWrite(out);
                }
                Log.i(TAG, "Exported advertised capabilities: " + target.getAbsolutePath());
            } catch (Exception error) {
                Log.e(TAG, "Capability export failed", error);
            } finally {
                RUNNING.set(false);
            }
        }
    }

    private static JSONObject collect(Context context) throws Exception {
        JSONObject report = new JSONObject();
        report.put("version", 1);
        report.put("generatedAtUnixMs", System.currentTimeMillis());
        report.put("evidence", "advertised_camera2_characteristics");
        report.put("tested", false);
        report.put("validationState", "not_tested");
        report.put("limitations", "Characteristics do not validate concurrent streams, actual frame rates, image quality, or accessible operating sessions. No cameras were opened.");
        JSONObject limits = new JSONObject();
        limits.put("maxCameras", MAX_CAMERAS);
        limits.put("maxSizesPerFormat", MAX_SIZES_PER_FORMAT);
        limits.put("maxArrayValues", MAX_ARRAY_VALUES);
        report.put("limits", limits);
        JSONObject device = new JSONObject();
        device.put("manufacturer", Build.MANUFACTURER);
        device.put("model", Build.MODEL);
        device.put("device", Build.DEVICE);
        device.put("buildId", Build.ID);
        device.put("sdkInt", Build.VERSION.SDK_INT);
        device.put("androidRelease", Build.VERSION.RELEASE);
        report.put("device", device);
        JSONObject app = new JSONObject();
        app.put("package", context.getPackageName());
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            put(app, "versionName", info.versionName);
            app.put("versionCode", info.getLongVersionCode());
        } catch (Exception error) {
            app.put("error", errorText(error));
        }
        report.put("app", app);
        JSONArray cameras = new JSONArray();
        report.put("cameras", cameras);
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            report.put("enumerationError", "CameraManager unavailable");
            return report;
        }
        Set<String> publicIds = new LinkedHashSet<>();
        try {
            String[] ids = manager.getCameraIdList();
            if (ids != null) Collections.addAll(publicIds, ids);
        } catch (Exception error) {
            report.put("enumerationError", errorText(error));
        }
        ArrayList<String> pending = new ArrayList<>(publicIds);
        Set<String> discovered = new LinkedHashSet<>(publicIds);
        report.put("publicCameraIdCount", publicIds.size());
        for (int index = 0; index < pending.size() && index < MAX_CAMERAS; index++) {
            String id = pending.get(index);
            JSONObject camera = new JSONObject();
            camera.put("id", id);
            camera.put("publicCameraId", publicIds.contains(id));
            camera.put("tested", false);
            cameras.put(camera);
            try {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                camera.put("characteristicsAccessible", true);
                JSONArray errors = new JSONArray();
                camera.put("errors", errors);
                put(camera, "hardwareLevel", read(c, CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL, errors));
                camera.put("capabilityCodes", values(read(c, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, errors)));
                put(camera, "lensFacing", read(c, CameraCharacteristics.LENS_FACING, errors));
                put(camera, "sensorOrientationDegrees", read(c, CameraCharacteristics.SENSOR_ORIENTATION, errors));
                camera.put("isoRange", range(read(c, CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, errors)));
                camera.put("exposureTimeNsRange", range(read(c, CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, errors)));
                put(camera, "maxFrameDurationNs", read(c, CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION, errors));
                put(camera, "sensorTimestampSource", read(c, CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE, errors));
                camera.put("videoStabilizationModes", values(read(c, CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES, errors)));
                camera.put("opticalStabilizationModes", values(read(c, CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION, errors)));
                camera.put("autofocusModes", values(read(c, CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, errors)));
                put(camera, "minimumFocusDistanceDiopters", read(c, CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, errors));
                put(camera, "focusDistanceCalibration", read(c, CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION, errors));
                camera.put("apertures", values(read(c, CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES, errors)));
                camera.put("focalLengthsMm", values(read(c, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS, errors)));
                Set<String> physicalSet = null;
                try {
                    physicalSet = c.getPhysicalCameraIds();
                } catch (Exception error) {
                    errors.put("physicalCameraIds: " + errorText(error));
                }
                ArrayList<String> physicalIds = new ArrayList<>();
                if (physicalSet != null) physicalIds.addAll(physicalSet);
                Collections.sort(physicalIds);
                JSONArray physical = new JSONArray();
                for (int n = 0; n < physicalIds.size() && n < MAX_CAMERAS; n++) {
                    String physicalId = physicalIds.get(n);
                    physical.put(physicalId);
                    if (discovered.add(physicalId)) pending.add(physicalId);
                }
                camera.put("physicalIds", physicalSet == null ? JSONObject.NULL : physical);
                camera.put("physicalIdCount", physicalIds.size());
                camera.put("physicalIdsTruncated", physicalIds.size() > MAX_CAMERAS);
                StreamConfigurationMap map = read(c, CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, errors);
                JSONArray streams = new JSONArray();
                streams.put(stream(map, ImageFormat.RAW_SENSOR, "RAW_SENSOR"));
                streams.put(stream(map, ImageFormat.YUV_420_888, "YUV_420_888"));
                streams.put(stream(map, ImageFormat.PRIVATE, "PRIVATE"));
                camera.put("outputStreams", streams);
            } catch (Exception error) {
                camera.put("characteristicsAccessible", camera.optBoolean("characteristicsAccessible", false));
                camera.put("error", errorText(error));
            }
        }
        report.put("discoveredCameraCount", discovered.size());
        report.put("camerasTruncated", pending.size() > MAX_CAMERAS);
        report.put("codeLegend", "Integer enum values use Android CameraCharacteristics constants; times are nanoseconds. Null means unavailable, not unsupported. Zero minimum/stall duration is the advertised value, not a measured frame rate; minimum duration zero can mean unavailable.");
        return report;
    }

    private static <T> T read(CameraCharacteristics c, CameraCharacteristics.Key<T> key, JSONArray errors) {
        try {
            return c.get(key);
        } catch (Exception error) {
            errors.put(key.getName() + ": " + errorText(error));
            return null;
        }
    }

    private static JSONObject stream(StreamConfigurationMap map, int format, String name) throws Exception {
        JSONObject stream = new JSONObject();
        stream.put("format", name);
        stream.put("formatCode", format);
        stream.put("tested", false);
        if (map == null) {
            stream.put("error", "Stream configuration map unavailable");
            return stream;
        }
        try {
            Size[] sizes = map.getOutputSizes(format);
            stream.put("advertised", sizes != null && sizes.length > 0);
            stream.put("sizeCount", sizes == null ? 0 : sizes.length);
            stream.put("sizesTruncated", sizes != null && sizes.length > MAX_SIZES_PER_FORMAT);
            JSONArray entries = new JSONArray();
            if (sizes != null) {
                for (int i = 0; i < sizes.length && i < MAX_SIZES_PER_FORMAT; i++) {
                    Size size = sizes[i];
                    if (size == null) continue;
                    JSONObject entry = new JSONObject();
                    entry.put("width", size.getWidth());
                    entry.put("height", size.getHeight());
                    try {
                        entry.put("minimumFrameDurationNs", map.getOutputMinFrameDuration(format, size));
                    } catch (Exception error) {
                        entry.put("minimumFrameDurationError", errorText(error));
                    }
                    try {
                        entry.put("stallDurationNs", map.getOutputStallDuration(format, size));
                    } catch (Exception error) {
                        entry.put("stallDurationError", errorText(error));
                    }
                    entries.put(entry);
                }
            }
            stream.put("sizes", entries);
        } catch (Exception error) {
            stream.put("error", errorText(error));
        }
        return stream;
    }

    private static Object range(Range<?> value) throws Exception {
        if (value == null) return JSONObject.NULL;
        JSONObject result = new JSONObject();
        result.put("lower", value.getLower());
        result.put("upper", value.getUpper());
        return result;
    }

    private static JSONObject values(Object array) throws Exception {
        JSONObject result = new JSONObject();
        if (array == null) {
            result.put("values", JSONObject.NULL);
            return result;
        }
        int count = java.lang.reflect.Array.getLength(array);
        JSONArray values = new JSONArray();
        for (int i = 0; i < count && i < MAX_ARRAY_VALUES; i++) {
            Object value = java.lang.reflect.Array.get(array, i);
            if (value instanceof Float && !Float.isFinite((Float) value)) value = JSONObject.NULL;
            values.put(value);
        }
        result.put("values", values);
        result.put("count", count);
        result.put("truncated", count > MAX_ARRAY_VALUES);
        return result;
    }

    private static void put(JSONObject object, String key, Object value) throws Exception {
        if (value instanceof Float && !Float.isFinite((Float) value)) value = null;
        object.put(key, value == null ? JSONObject.NULL : value);
    }

    private static String errorText(Exception error) {
        String text = error.getClass().getSimpleName() + ": " + error.getMessage();
        return text.length() > 240 ? text.substring(0, 240) : text;
    }
}
