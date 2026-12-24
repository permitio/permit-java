package io.permit.tools;

import java.io.File;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedArrayType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.TypeVariable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes the public API of a package and its subpackages as text, or compares it with a file.
 *
 * <p>The text has one line per type and member that a caller or subclass can use, with generic
 * types, parameter names, nullness annotations, checked exceptions and constant values. The {@code
 * internal} subpackage is left out.
 */
public final class ApiSnapshot {
    private static final String INDENT = "    ";

    private ApiSnapshot() {}

    /**
     * Runs the tool.
     *
     * @param args {@code update} or {@code check}, the class directory, the package, the file
     */
    public static void main(String[] args) throws IOException, ReflectiveOperationException {
        if (args.length != 4 || !List.of("update", "check").contains(args[0])) {
            throw new IllegalArgumentException(
                    "Usage: ApiSnapshot update|check CLASS_DIRECTORY PACKAGE FILE");
        }
        Path file = Path.of(args[3]);
        List<String> actual = snapshot(Path.of(args[1]), args[2]);
        if (args[0].equals("update")) {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, String.join("\n", actual) + "\n");
            return;
        }
        List<String> recorded = Files.exists(file) ? Files.readAllLines(file) : List.of();
        List<String> differences = differences(recorded, actual);
        if (!differences.isEmpty()) {
            System.err.println("The public API differs from " + file + ":");
            differences.forEach(System.err::println);
            System.err.println("If intended, run ./gradlew updateApiSnapshot and commit the file.");
            System.exit(1);
        }
    }

    static List<String> snapshot(Path classes, String root)
            throws IOException, ReflectiveOperationException {
        List<String> names;
        try (Stream<Path> files = Files.walk(classes.resolve(root.replace('.', '/')))) {
            names =
                    files.map(path -> classes.relativize(path).toString())
                            .filter(name -> name.endsWith(".class") && !name.contains("$"))
                            .map(name -> name.substring(0, name.length() - ".class".length()))
                            .map(name -> name.replace(File.separatorChar, '.'))
                            .filter(name -> !name.startsWith(root + ".internal."))
                            .sorted()
                            .toList();
        }
        List<String> lines = new ArrayList<>();
        for (String name : names) {
            Class<?> type = Class.forName(name, false, ApiSnapshot.class.getClassLoader());
            if (name.endsWith(".package-info")) {
                lines.add(shorten(annotations(type) + "package " + type.getPackageName()));
            } else if (Modifier.isPublic(type.getModifiers())) {
                lines.addAll(describe(type));
            }
        }
        return lines;
    }

    static List<String> describe(Class<?> type) {
        TreeSet<String> members = new TreeSet<>();
        addMembers(type, type, members);
        List<String> lines = new ArrayList<>();
        lines.add(header(type));
        members.forEach(member -> lines.add(INDENT + member));
        Arrays.stream(type.getDeclaredClasses())
                .filter(nested -> isVisible(nested.getModifiers(), type))
                .sorted(Comparator.comparing(Class::getName))
                .forEach(nested -> lines.addAll(describe(nested)));
        lines.replaceAll(ApiSnapshot::shorten);
        return lines;
    }

    static List<String> differences(List<String> recorded, List<String> actual) {
        List<String> added = new ArrayList<>(actual);
        List<String> result = new ArrayList<>();
        for (String line : recorded) {
            if (!added.remove(line)) result.add("- " + line);
        }
        added.forEach(line -> result.add("+ " + line));
        // The same lines in another order put a member under another type.
        if (result.isEmpty() && !recorded.equals(actual)) result.add("The lines moved.");
        return result;
    }

    /**
     * Adds the members of {@code owner}, and of its hidden supertypes, that {@code type} offers.
     */
    private static void addMembers(Class<?> type, Class<?> owner, Collection<String> members) {
        for (Field field : owner.getDeclaredFields()) {
            if (isVisible(field.getModifiers(), type) && !field.isSynthetic()) {
                members.add(describe(field));
            }
        }
        for (Method method : owner.getDeclaredMethods()) {
            if (isVisible(method.getModifiers(), type) && !method.isSynthetic()) {
                members.add(describe(method));
            }
        }
        if (owner == type) {
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                if (isVisible(constructor.getModifiers(), type) && !constructor.isSynthetic()) {
                    members.add(describe(constructor));
                }
            }
        }
        Stream.concat(Stream.ofNullable(owner.getSuperclass()), Stream.of(owner.getInterfaces()))
                .filter(parent -> !Modifier.isPublic(parent.getModifiers()))
                .forEach(parent -> addMembers(type, parent, members));
    }

    private static boolean isVisible(int modifiers, Class<?> owner) {
        return Modifier.isPublic(modifiers)
                || Modifier.isProtected(modifiers) && !Modifier.isFinal(owner.getModifiers());
    }

    /** Nullness annotations are on most lines, so they go without their package. */
    private static String shorten(String line) {
        return line.replaceAll("@org\\.jspecify\\.annotations\\.(\\w+)\\(\\)", "@$1");
    }

    private static String header(Class<?> type) {
        StringBuilder text = new StringBuilder(annotations(type));
        text.append(modifiers(type.getModifiers() & ~Modifier.INTERFACE));
        if (type.isSealed()) text.append("sealed ");
        text.append(kind(type)).append(type.getName()).append(typeParameters(type));
        if (type.isRecord()) {
            text.append(
                    Arrays.stream(type.getRecordComponents())
                            .map(part -> part.getAnnotatedType() + " " + part.getName())
                            .collect(Collectors.joining(", ", "(", ")")));
        }
        AnnotatedType parent = type.getAnnotatedSuperclass();
        if (parent != null && parent.getType() != Object.class) {
            text.append(" extends ").append(parent);
        }
        String join = type.isInterface() ? " extends " : " implements ";
        text.append(list(join, type.getAnnotatedInterfaces()));
        if (type.isSealed()) {
            text.append(
                    Arrays.stream(type.getPermittedSubclasses())
                            .map(Class::getName)
                            .sorted()
                            .collect(Collectors.joining(", ", " permits ", "")));
        }
        return text.toString();
    }

    private static String kind(Class<?> type) {
        if (type.isAnnotation()) return "@interface ";
        if (type.isInterface()) return "interface ";
        if (type.isEnum()) return "enum ";
        return type.isRecord() ? "record " : "class ";
    }

    private static String describe(Field field) {
        String text =
                annotations(field)
                        + modifiers(field.getModifiers())
                        + field.getAnnotatedType()
                        + " "
                        + field.getName();
        boolean constant =
                Modifier.isStatic(field.getModifiers())
                        && Modifier.isFinal(field.getModifiers())
                        && (field.getType().isPrimitive() || field.getType() == String.class);
        return constant ? text + " = " + constant(field) : text;
    }

    /** Callers compile the value of a constant into their own classes. */
    private static String constant(Field field) {
        try {
            field.setAccessible(true);
            Object value = field.get(null);
            if (!(value instanceof String string)) return String.valueOf(value);
            return '"' + string.replace("\\", "\\\\").replace("\n", "\\n") + '"';
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read the constant " + field, e);
        }
    }

    private static String describe(Method method) {
        return annotations(method)
                + modifiers(method.getModifiers() & Modifier.methodModifiers())
                + (method.isDefault() ? "default " : "")
                + typeParameters(method)
                + method.getAnnotatedReturnType()
                + " "
                + method.getName()
                + signature(method);
    }

    private static String describe(Constructor<?> constructor) {
        return annotations(constructor)
                + modifiers(constructor.getModifiers())
                + typeParameters(constructor)
                + "<init>"
                + signature(constructor);
    }

    private static String signature(Executable executable) {
        List<String> parameters = new ArrayList<>();
        for (Parameter parameter : executable.getParameters()) {
            if (!parameter.isNamePresent()) {
                throw new IllegalStateException("Compile with -parameters: " + executable);
            }
            AnnotatedType type = parameter.getAnnotatedType();
            String text =
                    parameter.isVarArgs() && type instanceof AnnotatedArrayType array
                            ? array.getAnnotatedGenericComponentType() + "..."
                            : type.toString();
            parameters.add(text + " " + parameter.getName());
        }
        return "("
                + String.join(", ", parameters)
                + ")"
                + list(" throws ", executable.getAnnotatedExceptionTypes());
    }

    private static String typeParameters(GenericDeclaration declaration) {
        TypeVariable<?>[] variables = declaration.getTypeParameters();
        if (variables.length == 0) return "";
        String text =
                Arrays.stream(variables)
                        .map(ApiSnapshot::describe)
                        .collect(Collectors.joining(", ", "<", ">"));
        return declaration instanceof Class<?> ? text : text + " ";
    }

    private static String describe(TypeVariable<?> variable) {
        String bounds =
                Arrays.stream(variable.getAnnotatedBounds())
                        .map(AnnotatedType::toString)
                        .collect(Collectors.joining(" & "));
        return bounds.equals("java.lang.Object")
                ? variable.getName()
                : variable.getName() + " extends " + bounds;
    }

    private static String list(String prefix, AnnotatedType[] types) {
        if (types.length == 0) return "";
        return Arrays.stream(types)
                .map(AnnotatedType::toString)
                .sorted()
                .collect(Collectors.joining(", ", prefix, ""));
    }

    private static String modifiers(int modifiers) {
        int hidden = Modifier.SYNCHRONIZED | Modifier.NATIVE | Modifier.STRICT;
        String text = Modifier.toString(modifiers & ~hidden);
        return text.isEmpty() ? "" : text + " ";
    }

    private static String annotations(AnnotatedElement element) {
        return Arrays.stream(element.getDeclaredAnnotations())
                .map(Annotation::toString)
                .sorted()
                .map(text -> text + " ")
                .collect(Collectors.joining());
    }
}
