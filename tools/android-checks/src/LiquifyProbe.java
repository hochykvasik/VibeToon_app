import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/** Exercises production queue and PNG writer supplied in the APK on CLASSPATH. */
public final class LiquifyProbe {
    private static Class<?> queueClass, targetClass, snapshotClass, function1, function2, continuationClass;
    private static Object pngWriter, emptyContext;
    private static Method enqueue, pending, latest, acknowledge, remap, clear, flush, pngWrite, pngWriteRgba;
    private static int passed;
    private static final String PROJECT = "probe-project";
    private static final int[] ORIGINAL = {0xFF102030, 0xFF405060, 0xFF708090, 0xFFA0B0C0};
    private static final int[] FIRST = {0xFFEF5350, 0xFF42A5F5, 0xFF66BB6A, 0xFFFFCA28};
    private static final int[] SECOND = {0xFF112233, 0xFF445566, 0xFF778899, 0xFFAABBCC};

    interface Write { boolean run(Object snapshot) throws Throwable; }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static Object call(Method method, Object instance, Object... args) throws Throwable {
        try { return method.invoke(instance, args); }
        catch (InvocationTargetException error) { throw error.getCause(); }
    }
    private static Object get(Object instance, String name) throws Throwable {
        return call(instance.getClass().getMethod(name), instance);
    }
    private static Object queue() throws Throwable { return queueClass.getConstructor().newInstance(); }
    private static Object target(String project, int layer, File file) throws Throwable {
        return targetClass.getConstructor(String.class, int.class, String.class).newInstance(project, layer, file.getAbsolutePath());
    }
    private static Object add(Object queue, Object target, int[] pixels, long generation) throws Throwable {
        return call(enqueue, queue, target, 2, 2, pixels, generation);
    }
    private static int count(Object queue, String project) throws Throwable {
        return ((List<?>) call(pending, queue, project)).size();
    }
    private static File fileOf(Object snapshot) throws Throwable {
        Object target = get(snapshot, "getTarget");
        return new File((String) get(target, "getFile"));
    }
    private static void writePng(int[] pixels, File file) throws Throwable {
        call(pngWrite, pngWriter, pixels, 2, 2, file);
    }
    private static void writeSnapshot(Object snapshot) throws Throwable { writeSnapshot(snapshot, fileOf(snapshot)); }
    private static void writeSnapshot(Object snapshot, File file) throws Throwable {
        int width = (Integer) get(snapshot, "getWidth");
        int height = (Integer) get(snapshot, "getHeight");
        int[] pixels = (int[]) get(snapshot, "copyPixels");
        call(pngWrite, pngWriter, pixels, width, height, file);
    }
    private static void assertPng(File file, int[] expected) {
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        check(bitmap != null, "Cannot decode PNG " + file);
        try {
            check(bitmap.getWidth() == 2 && bitmap.getHeight() == 2, "PNG geometry differs " + file);
            int[] pixels = new int[4];
            bitmap.getPixels(pixels, 0, 2, 0, 0, 2, 2);
            check(Arrays.equals(expected, pixels), "PNG pixels differ " + file + " " + Arrays.toString(pixels));
        } finally { bitmap.recycle(); }
    }
    private static byte[] readRgba(File file, int width, int height) {
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        check(bitmap != null, "Cannot decode PNG " + file);
        try {
            check(bitmap.getWidth() == width && bitmap.getHeight() == height, "PNG geometry differs");
            check(bitmap.getConfig() == Bitmap.Config.ARGB_8888 && bitmap.isPremultiplied(), "Unexpected bitmap format");
            check(bitmap.getRowBytes() == width * 4, "Unexpected bitmap row stride");
            ByteBuffer buffer = ByteBuffer.allocate(width * height * 4);
            bitmap.copyPixelsToBuffer(buffer);
            return buffer.array();
        } finally { bitmap.recycle(); }
    }
    private static void checkRgbaRoundTrip(File base) throws Throwable {
        int width = 256, height = 256;
        byte[] source = new byte[8 + width * height * 4 + 11];
        Arrays.fill(source, (byte) 71);
        for (int alpha = 0; alpha < 256; alpha++) for (int channel = 0; channel < 256; channel++) {
            int offset = 8 + (alpha * width + channel) * 4;
            source[offset] = (byte) Math.min(channel, alpha);
            source[offset + 1] = (byte) Math.min(255 - channel, alpha);
            source[offset + 2] = (byte) (alpha / 2);
            source[offset + 3] = (byte) alpha;
        }
        byte[] original = source.clone();
        byte[] expected = Arrays.copyOfRange(source, 8, 8 + width * height * 4);
        File file = new File(base, "alpha-roundtrip.png");
        call(pngWriteRgba, pngWriter, source, 8, width, height, file);
        check(Arrays.equals(original, source), "Writer changed source pixels");
        byte[] decoded = readRgba(file, width, height);
        check(Arrays.equals(expected, decoded), "PNG round trip changed premultiplied channels");
        for (int iteration = 0; iteration < 4; iteration++) {
            call(pngWriteRgba, pngWriter, decoded, 0, width, height, file);
            decoded = readRgba(file, width, height);
            check(Arrays.equals(expected, decoded), "Repeated PNG save changed premultiplied channels");
        }
        Class<?> exportClass = Class.forName("com.vibetoon.domain.export.ExportPixels");
        Object converter = exportClass.getField("INSTANCE").get(null);
        Method toArgb = exportClass.getMethod("argbFromRgbaForBitmap", byte[].class, int.class, int.class);
        File snapshotFile = new File(base, "alpha-snapshot-roundtrip.png");
        for (int iteration = 0; iteration < 5; iteration++) {
            int[] straight = (int[]) call(toArgb, converter, decoded, 0, width * height);
            call(pngWrite, pngWriter, straight, width, height, snapshotFile);
            decoded = readRgba(snapshotFile, width, height);
            check(Arrays.equals(expected, decoded), "ARGB snapshot PNG round trip changed premultiplied channels");
        }
        pass("Every valid alpha/channel pair survives raw and ARGB snapshot PNG publication and four resaves");
    }
    private static void checkRgbaValidation(File base) throws Throwable {
        File file = new File(base, "invalid-rgba.png");
        int[][] invalid = {{-1, 1, 1}, {0, 0, 1}, {0, 1, 0}, {1, 1, 1},
            {0, Integer.MAX_VALUE, Integer.MAX_VALUE}, {Integer.MAX_VALUE, 1, 1}};
        for (int[] value : invalid) {
            boolean rejected = false;
            try { call(pngWriteRgba, pngWriter, new byte[4], value[0], value[1], value[2], file); }
            catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected && !file.exists(), "Invalid RGBA geometry was accepted");
        }
        pass("Raw PNG writer rejects invalid offsets and geometry without publishing a file");
    }
    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        if (method.getName().equals("toString")) return "LiquifyProbeCallback";
        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
        if (method.getName().equals("equals")) return proxy == args[0];
        throw new AssertionError("Unexpected callback " + method);
    }
    private static boolean flush(Object queue, String project, Write write) throws Throwable {
        ClassLoader loader = queueClass.getClassLoader();
        Object predicate = Proxy.newProxyInstance(loader, new Class<?>[]{function1}, (proxy, method, args) -> {
            if (method.getName().equals("invoke")) return Boolean.TRUE;
            return objectMethod(proxy, method, args);
        });
        Object writer = Proxy.newProxyInstance(loader, new Class<?>[]{function2}, (proxy, method, args) -> {
            if (method.getName().equals("invoke")) return write.run(args[0]);
            return objectMethod(proxy, method, args);
        });
        Object continuation = Proxy.newProxyInstance(loader, new Class<?>[]{continuationClass}, (proxy, method, args) -> {
            if (method.getName().equals("getContext")) return emptyContext;
            if (method.getName().equals("resumeWith")) throw new AssertionError("Unexpected asynchronous continuation");
            return objectMethod(proxy, method, args);
        });
        Object result = call(flush, queue, project, predicate, writer, continuation);
        check(result instanceof Boolean, "Synchronous production flush unexpectedly suspended");
        return (Boolean) result;
    }
    private static void pass(String label) { passed++; System.out.println("PASS " + label); }

    public static void main(String[] args) throws Throwable {
        if (args.length != 1) throw new IllegalArgumentException("Expected isolated base directory");
        File base = new File(args[0]).getCanonicalFile();
        check(base.getPath().matches("/data/local/tmp/vibetoon-checks-[0-9a-f]{32}/liquify"), "Unsafe probe directory");
        check(!base.exists() && base.mkdirs(), "Probe directory must be new");
        queueClass = Class.forName("com.vibetoon.domain.project.LiquifySaveQueue");
        targetClass = Class.forName("com.vibetoon.domain.project.LiquifySaveQueue$Target");
        snapshotClass = Class.forName("com.vibetoon.domain.project.LiquifySaveQueue$Snapshot");
        function1 = Class.forName("kotlin.jvm.functions.Function1");
        function2 = Class.forName("kotlin.jvm.functions.Function2");
        continuationClass = Class.forName("kotlin.coroutines.Continuation");
        emptyContext = Class.forName("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null);
        enqueue = queueClass.getMethod("enqueue", targetClass, int.class, int.class, int[].class, long.class);
        pending = queueClass.getMethod("pending", String.class);
        latest = queueClass.getMethod("latest", targetClass);
        acknowledge = queueClass.getMethod("acknowledge", snapshotClass);
        remap = queueClass.getMethod("remap", String.class, int.class, String.class, String.class);
        clear = queueClass.getMethod("clear");
        flush = queueClass.getMethod("flush", String.class, function1, function2, continuationClass);
        Class<?> pngClass = Class.forName("com.vibetoon.data.RasterPngFiles");
        pngWriter = pngClass.getField("INSTANCE").get(null);
        pngWrite = pngClass.getMethod("write", int[].class, int.class, int.class, File.class);
        pngWriteRgba = pngClass.getMethod("writeRgba", byte[].class, int.class, int.class, int.class, File.class);
        System.out.println("Production classes loaded from " + queueClass.getClassLoader());

        Object q = queue();
        File failDir = new File(base, "readonly");
        check(failDir.mkdir(), "Cannot create readonly test directory");
        File target = new File(failDir, "image.png");
        writePng(ORIGINAL, target);
        byte[] previous = Files.readAllBytes(target.toPath());
        int[] input = FIRST.clone();
        Object identity = target(PROJECT, 17, target);
        Object snapshot = add(q, identity, input, 1L);
        Arrays.fill(input, 0);
        check(Arrays.equals((int[]) get(snapshot, "copyPixels"), FIRST), "Snapshot aliases input pixels");
        pass("Snapshot remains immutable after caller releases pixels");
        check(failDir.setWritable(false, false), "Cannot prohibit writes to probe directory");
        check(!failDir.canWrite(), "Probe must run without root write bypass");
        final boolean[] failure = {false};
        try {
            boolean saved = flush(q, PROJECT, entry -> {
                try { writeSnapshot(entry); return true; }
                catch (IOException expected) {
                    failure[0] = true;
                    System.out.println("EXPECTED " + expected.getClass().getName() + " " + expected.getMessage());
                    return false;
                }
            });
            check(!saved && failure[0] && count(q, PROJECT) == 1, "Failed write lost pending snapshot");
            check(Arrays.equals(previous, Files.readAllBytes(target.toPath())), "Failure changed original PNG");
            assertPng(target, ORIGINAL);
            check(failDir.list().length == 1, "Failed write leaked temporary file");
        } finally { check(failDir.setWritable(true, true), "Cannot restore test directory permissions"); }
        pass("Real Android EACCES preserves original PNG and pending snapshot");
        check(flush(q, PROJECT, entry -> { writeSnapshot(entry); return true; }), "Retry did not finish");
        check(count(q, PROJECT) == 0, "Retry did not acknowledge saved snapshot");
        assertPng(target, FIRST);
        pass("Retry after disk recovery publishes exact PNG pixels");

        final Object concurrent = queue();
        final Object concurrentTarget = target(PROJECT, 21, new File(base, "newer.png"));
        add(concurrent, concurrentTarget, FIRST, 2L);
        boolean firstDone = flush(concurrent, PROJECT, entry -> {
            writeSnapshot(entry);
            add(concurrent, concurrentTarget, SECOND, 3L);
            return true;
        });
        check(!firstDone && count(concurrent, PROJECT) == 1, "Old completion removed a newer snapshot");
        assertPng(new File(base, "newer.png"), FIRST);
        check(flush(concurrent, PROJECT, entry -> { writeSnapshot(entry); return true; }), "Newer snapshot retry failed");
        assertPng(new File(base, "newer.png"), SECOND);
        pass("New stroke enqueued during write survives old acknowledgement");

        Object frames = queue();
        File frameA = new File(base, "frame-a.png"), frameB = new File(base, "frame-b.png");
        add(frames, target(PROJECT, 27, frameA), FIRST, 4L);
        add(frames, target(PROJECT, 27, frameB), SECOND, 5L);
        check(flush(frames, PROJECT, entry -> { writeSnapshot(entry); return true; }), "Frame saves remain pending");
        assertPng(frameA, FIRST); assertPng(frameB, SECOND);
        pass("Two drawings of one layer save into their own files");

        final Object versioned = queue();
        final File oldFile = new File(base, "old-raster.png"), newFile = new File(base, "new-raster.png");
        writePng(ORIGINAL, oldFile);
        Object oldTarget = target(PROJECT, 31, oldFile);
        final Object newTarget = target(PROJECT, 31, newFile);
        add(versioned, oldTarget, FIRST, 6L);
        boolean versionDone = flush(versioned, PROJECT, entry -> {
            writeSnapshot(entry, newFile);
            call(remap, versioned, PROJECT, 31, oldFile.getAbsolutePath(), newFile.getAbsolutePath());
            add(versioned, newTarget, SECOND, 7L);
            return true;
        });
        check(!versionDone && count(versioned, PROJECT) == 1, "Remap or late acknowledgement lost newer version");
        assertPng(oldFile, ORIGINAL); assertPng(newFile, FIRST);
        check(flush(versioned, PROJECT, entry -> { writeSnapshot(entry); return true; }), "Remapped retry failed");
        assertPng(newFile, SECOND); assertPng(oldFile, ORIGINAL);
        pass("Versioned remap preserves old raster and newer pending revision");

        Object projects = queue();
        File projectA = new File(base, "project-a.png"), projectB = new File(base, "project-b.png");
        add(projects, target("first-project", 1, projectA), FIRST, 8L);
        add(projects, target("second-project", 1, projectB), SECOND, 8L);
        check(flush(projects, "first-project", entry -> { writeSnapshot(entry); return true; }), "First project save failed");
        check(count(projects, "second-project") == 1 && !projectB.exists(), "First project touched second project snapshot");
        assertPng(projectA, FIRST);
        check(flush(projects, "second-project", entry -> { writeSnapshot(entry); return true; }), "Second project save failed");
        assertPng(projectB, SECOND);
        pass("Project-scoped flush leaves other projects untouched");

        Object discarded = queue();
        Object discardTarget = target(PROJECT, 41, new File(base, "discard.png"));
        Object discardedSnapshot = add(discarded, discardTarget, FIRST, 9L);
        call(clear, discarded);
        Object latestSnapshot = add(discarded, discardTarget, SECOND, 10L);
        check(!(Boolean) call(acknowledge, discarded, discardedSnapshot), "Old session acknowledgement removed a new snapshot");
        check(call(latest, discarded, discardTarget) == latestSnapshot, "New snapshot was lost after old acknowledgement");
        call(clear, discarded);
        check(flush(discarded, PROJECT, entry -> { throw new AssertionError("Discarded snapshot was written"); }), "Discarded queue was not empty");
        check(!new File(base, "discard.png").exists(), "Discard created a file");
        pass("Discard clears work and old acknowledgements cannot affect new session");
        checkRgbaRoundTrip(base);
        checkRgbaValidation(base);
        System.out.println("RESULT " + passed + "/10 passed in " + base);
    }
}
