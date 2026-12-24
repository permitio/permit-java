package io.permit.tools;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What a compiled class refers to, from the constant pool of its file. See JVMS 4.4.
 *
 * @param classes the names of the classes, such as {@code java/lang/String}
 * @param methods the methods that it calls
 */
public record ClassFile(Set<String> classes, List<Method> methods) {
    /** A method, with the name of its class and the descriptor of its parameters and result. */
    public record Method(String owner, String name, String descriptor) {}

    public static ClassFile read(Path file) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            in.skipNBytes(8);
            Object[] constants = new Object[in.readUnsignedShort()];
            List<Integer> classes = new ArrayList<>();
            List<int[]> methods = new ArrayList<>();
            for (int i = 1; i < constants.length; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> constants[i] = in.readUTF();
                    case 7 -> {
                        constants[i] = in.readUnsignedShort();
                        classes.add(i);
                    }
                    case 10, 11 ->
                            methods.add(new int[] {in.readUnsignedShort(), in.readUnsignedShort()});
                    case 12 ->
                            constants[i] =
                                    new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                    case 8, 16, 19, 20 -> in.skipNBytes(2);
                    case 15 -> in.skipNBytes(3);
                    case 3, 4, 9, 17, 18 -> in.skipNBytes(4);
                    case 5, 6 -> {
                        in.skipNBytes(8);
                        i++;
                    }
                    default -> throw new IOException("Unknown constant " + tag + " in " + file);
                }
            }
            Set<String> names = new HashSet<>();
            for (int type : classes) names.add(className(constants, type));
            List<Method> called = new ArrayList<>();
            for (int[] method : methods) {
                int[] nameAndType = (int[]) constants[method[1]];
                called.add(
                        new Method(
                                className(constants, method[0]),
                                (String) constants[nameAndType[0]],
                                (String) constants[nameAndType[1]]));
            }
            return new ClassFile(names, called);
        }
    }

    private static String className(Object[] constants, int type) {
        return (String) constants[(int) constants[type]];
    }
}
