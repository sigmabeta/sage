import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/**
 * Links every class in a folder's jars without running any of its code, so that the JVM verifies the bytecode. Prints one
 * line per class that fails: its name, the error and, when a class is missing, that class's name, separated by tabs. The
 * names of all classes go to the file named second. A jar's classes for newer JDKs count up to the JDK that runs this.
 */
public class LinkClasses {
    public static void main(String[] args) throws Exception {
        var urls = new ArrayList<URL>();
        var names = new TreeSet<String>();
        for (File jar : new File(args[0]).listFiles((folder, name) -> name.endsWith(".jar"))) {
            urls.add(jar.toURI().toURL());
            try (var file = new JarFile(jar, true, ZipFile.OPEN_READ, Runtime.version())) {
                file.versionedStream().map(entry -> entry.getName())
                    .filter(name -> name.endsWith(".class") && !name.startsWith("META-INF/") && !name.endsWith("module-info.class"))
                    .forEach(name -> names.add(name.substring(0, name.length() - 6).replace('/', '.')));
            }
        }
        Files.write(Path.of(args[1]), names);
        var loader = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
        int linked = 0;
        for (String name : names) {
            try {
                Class.forName(name, false, loader).getDeclaredMethods(); // Asking for the methods links the class.
                linked++;
            } catch (NoClassDefFoundError error) {
                String message = String.valueOf(error.getMessage());
                // With a space it is another complaint, such as "a/B (wrong name: a/C)".
                if (message.contains(" ")) report(name, error);
                else System.out.println(name + "\tNoClassDefFoundError\t" + message.replace('/', '.'));
            } catch (Throwable error) {
                report(name, error);
            }
        }
        System.out.println("linked " + linked + " of " + names.size());
    }

    private static void report(String name, Throwable error) {
        System.out.println(name + "\t" + error.toString().lines().findFirst().orElse("").replace('\t', ' ') + "\t");
    }
}
