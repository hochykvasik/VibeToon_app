import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Runs production code from the APK supplied on CLASSPATH. No replacement implementation lives here. */
public final class SaveProbe {
    private static int passed;
    private static Method atomic;
    private static Object safeFiles;
    private static Method exportReplace;
    private static Object exportFiles;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void write(File file, String text) throws IOException {
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            stream.getFD().sync();
        }
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void invoke(Method method, Object instance, File tmp, File target) throws Throwable {
        try {
            method.invoke(instance, tmp, target);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private static void expectFailure(Method method, Object instance, File tmp, File target) throws Throwable {
        try {
            invoke(method, instance, tmp, target);
        } catch (IOException expected) {
            System.out.println("EXPECTED " + expected.getClass().getName() + " " + expected.getMessage());
            return;
        }
        throw new AssertionError("Expected IOException for " + target);
    }

    private static void pass(String name) {
        passed++;
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) throws Throwable {
        if (args.length != 1) throw new IllegalArgumentException("Expected isolated base directory");
        File base = new File(args[0]).getCanonicalFile();
        check(base.getPath().matches("/data/local/tmp/vibetoon-checks-[0-9a-f]{32}/save"), "Unsafe probe directory");
        check(!base.exists() && base.mkdirs(), "Probe directory must be newly created");
        Class<?> safeClass = Class.forName("com.vibetoon.domain.project.SafeFiles");
        safeFiles = safeClass.getField("INSTANCE").get(null);
        atomic = safeClass.getMethod("replaceAtomically", File.class, File.class);
        Class<?> exportClass = Class.forName("com.vibetoon.domain.export.ExportFiles");
        exportFiles = exportClass.getField("INSTANCE").get(null);
        exportReplace = exportClass.getMethod("replace", File.class, File.class);
        System.out.println("Production classes loaded from " + safeClass.getClassLoader());

        File target = new File(base, "project.json");
        File tmp = new File(base, "project.json.tmp");
        write(tmp, "first-project");
        invoke(atomic, safeFiles, tmp, target);
        check(target.isFile() && read(target).equals("first-project"), "First publish differs");
        check(!tmp.exists(), "First publish left tmp");
        pass("SafeFiles creates target atomically");

        for (int i = 1; i <= 25; i++) {
            String next = "replacement-" + i;
            write(tmp, next);
            invoke(atomic, safeFiles, tmp, target);
            check(read(target).equals(next), "Replacement differs at " + i);
            check(!tmp.exists(), "Replacement left tmp at " + i);
        }
        pass("SafeFiles replaces existing target 25 times");

        String old = read(target);
        expectFailure(atomic, safeFiles, tmp, target);
        check(read(target).equals(old), "Missing tmp changed old target");
        check(!tmp.exists(), "Missing tmp appeared");
        pass("SafeFiles missing tmp preserves old target");

        File directoryTarget = new File(base, "occupied-directory");
        check(directoryTarget.mkdir(), "Cannot create occupied directory");
        File child = new File(directoryTarget, "keep.txt");
        write(child, "keep-child");
        write(tmp, "keep-temporary-file");
        expectFailure(atomic, safeFiles, tmp, directoryTarget);
        check(directoryTarget.isDirectory() && read(child).equals("keep-child"), "Failure changed directory child");
        check(tmp.isFile() && read(tmp).equals("keep-temporary-file"), "Failure lost temporary file");
        pass("SafeFiles directory failure preserves tmp and child");

        File exportTarget = new File(base, "export.mp4");
        File exportTmp = new File(base, "export.mp4.tmp");
        write(exportTarget, "old-export");
        expectFailure(exportReplace, exportFiles, exportTmp, exportTarget);
        check(read(exportTarget).equals("old-export"), "Export missing tmp changed old target");
        pass("ExportFiles missing tmp preserves old target");

        write(exportTmp, "new-export");
        invoke(exportReplace, exportFiles, exportTmp, exportTarget);
        check(read(exportTarget).equals("new-export") && !exportTmp.exists(), "Export replacement differs");
        pass("ExportFiles publishes existing replacement");
        System.out.println("RESULT " + passed + "/6 passed in " + base);
    }
}
