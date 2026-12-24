import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.jar.JarFile;

/**
 * Links every class in a folder's jars without running any of its code, so that the JVM verifies the bytecode. Prints one
 * line per class that fails: its name, the error and, when a class is missing, that class's name, separated by tabs.
 */
public class LinkClasses {
    public static void main(String[] args) throws Exception {
        var urls = new ArrayList<URL>();
        var names = new TreeSet<String>();
        for (File jar : new File(args[0]).listFiles((folder, name) -> name.endsWith(".jar"))) {
            urls.add(jar.toURI().toURL());
            try (var file = new JarFile(jar)) {
                file.stream().map(entry -> entry.getName())
                    .filter(name -> name.endsWith(".class") && !name.startsWith("META-INF/") && !name.endsWith("module-info.class"))
                    .forEach(name -> names.add(name.substring(0, name.length() - 6).replace('/', '.')));
            }
        }
        var loader = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
        int linked = 0;
        for (String name : names) {
            try {
                Class.forName(name, false, loader).getDeclaredMethods(); // Asking for the methods links the class.
                linked++;
            } catch (NoClassDefFoundError error) {
                System.out.println(name + "\tNoClassDefFoundError\t" + String.valueOf(error.getMessage()).replace('/', '.'));
            } catch (Throwable error) {
                System.out.println(name + "\t" + error.toString().lines().findFirst().orElse("").replace('\t', ' ') + "\t");
            }
        }
        System.out.println("linked " + linked + " of " + names.size());
    }
}
