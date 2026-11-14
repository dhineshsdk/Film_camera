package android.util;

import java.io.*;
import java.nio.file.*;

/** Host-only stand-in for the Android storage primitive, never packaged in the app. */
public final class AtomicFile {
    private final File base;
    public AtomicFile(File base) { this.base = base; }
    public File getBaseFile() { return base; }
    public FileInputStream openRead() throws IOException { return new FileInputStream(base); }
    public FileOutputStream startWrite() throws IOException { return new FileOutputStream(base + ".new"); }
    public void finishWrite(FileOutputStream out) throws IOException {
        out.getFD().sync(); out.close();
        Files.move(new File(base + ".new").toPath(), base.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    public void failWrite(FileOutputStream out) {
        try { out.close(); } catch (IOException ignored) { }
        new File(base + ".new").delete();
    }
}
