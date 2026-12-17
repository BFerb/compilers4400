import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import javax.tools.*;

/** Build the end-to-end driver from Project8, including on case-insensitive filesystems. */
public class BuildCompiler {
    private static JavaFileObject treeSource(String name, String code) {
        URI uri = URI.create("string:///Tree/" + name + ".java");
        return new SimpleJavaFileObject(uri, JavaFileObject.Kind.SOURCE) {
            public CharSequence getCharContent(boolean ignoreEncodingErrors) { return code; }
        };
    }

    private static String committedTree(String name) throws Exception {
        String path = "Project8/Tree/" + name + ".java";
        Process git = new ProcessBuilder("git", "show", "HEAD:" + path)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String code = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (git.waitFor() != 0) throw new IOException("Could not recover " + path);
        return code;
    }

    private static void compile(Path jar) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IOException("A JDK is required");
        List<Path> files = new ArrayList<>();
        Map<String, String> trees = new HashMap<>();
        for (String pkg : List.of("Absyn", "Assem", "Canon", "Frame", "Parse", "Riscv",
                                  "Semant", "Symbol", "Temp", "Translate", "Tree", "Types")) {
            try (DirectoryStream<Path> sources = Files.newDirectoryStream(Path.of(pkg), "*.java")) {
                for (Path source : sources) {
                    // The legacy assembly-stage CLI alone needs a JavaCC-generated IR reader.
                    if (source.equals(Path.of("Assem", "Main.java"))) continue;
                    if (pkg.equals("Tree") && source.getFileName().toString().equalsIgnoreCase("Exp.java")) {
                        String code = Files.readString(source);
                        String name = code.matches("(?s).*\\bclass\\s+EXP\\b.*") ? "EXP" : "Exp";
                        trees.put(name, code);
                    } else {
                        files.add(source);
                    }
                }
            }
        }
        Map<String, ByteArrayOutputStream> classes = new TreeMap<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            // Keep class bytes in memory until we can write their case-sensitive JAR entries.
            var output = new ForwardingJavaFileManager<StandardJavaFileManager>(manager) {
                @Override public JavaFileObject getJavaFileForOutput(Location location, String name,
                        JavaFileObject.Kind kind, FileObject sibling) {
                    String entry = name.replace('.', '/') + kind.extension;
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    classes.put(entry, bytes);
                    return new SimpleJavaFileObject(URI.create("classes:///" + entry), kind) {
                        @Override public java.io.OutputStream openOutputStream() { return bytes; }
                    };
                }
            };
            List<JavaFileObject> units = new ArrayList<>();
            manager.getJavaFileObjectsFromPaths(files).forEach(units::add);
            for (String name : List.of("Exp", "EXP")) {
                String code = trees.get(name);
                units.add(treeSource(name, code == null ? committedTree(name) : code));
            }
            if (!compiler.getTask(null, output, null, List.of("-proc:none", "-implicit:none"),
                    null, units).call()) throw new IOException("MiniJava compiler build failed");
        }
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Main-Class", "Assem.Compiler");
        try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            for (var entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                entry.getValue().writeTo(out);
                out.closeEntry();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1) throw new IllegalArgumentException("Usage: java BuildCompiler.java [output.jar]");
        Path output = Path.of(args.length == 1 ? args[0] : "build/minijava.jar").toAbsolutePath();
        Files.createDirectories(output.getParent());
        Path temp = Files.createTempDirectory(output.getParent(), "minijava-build-");
        Path jar = temp.resolve("compiler.jar");
        try {
            compile(jar);
            Files.move(jar, output, StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Built " + output);
        } finally {
            Files.deleteIfExists(jar);
            Files.delete(temp);
        }
    }
}
