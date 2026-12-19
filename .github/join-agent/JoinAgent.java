import java.io.ByteArrayOutputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;

/**
 * CI only: sends old authlib's Mojang session calls to {@code minecraft.api.session.host}, for the Ornithe targets.
 *
 * <p>PolyPlus signs in by joining through Minecraft's own session service. Newer authlib reads the
 * {@code minecraft.api.*.host} properties, but 1.8.9's (1.5.x) has {@code https://sessionserver.mojang.com} built into
 * its constants. This agent rewrites those strings in authlib's constant pools, the only place a compile-time constant
 * lives, as each class loads: no bytecode is generated, so it works on any class file version. Nothing happens without
 * the property.
 */
public final class JoinAgent {
    private static final String MOJANG = "https://sessionserver.mojang.com";

    private JoinAgent() {
    }

    public static void premain(String args, Instrumentation instrumentation) {
        final String host = System.getProperty("minecraft.api.session.host");
        if (host == null || host.isEmpty()) return;
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
                if (name == null || !name.startsWith("com/mojang/authlib/")) return null;
                try {
                    byte[] out = redirect(bytes, host);
                    if (out != null) System.out.println("[join-agent] " + name + ": " + MOJANG + " -> " + host);
                    return out;
                } catch (RuntimeException e) {
                    System.out.println("[join-agent] " + name + " left as is: " + e);
                    return null;
                }
            }
        });
    }

    /** The class with every constant string starting with Mojang's session server moved to host, or null if none does. */
    static byte[] redirect(byte[] in, String host) {
        int count = ((in[8] & 0xff) << 8) | (in[9] & 0xff);
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length + 64);
        out.write(in, 0, 10);
        int p = 10;
        boolean changed = false;
        for (int i = 1; i < count; i++) {
            int tag = in[p] & 0xff;
            if (tag == 1) { // CONSTANT_Utf8: u2 length, then the bytes
                int length = ((in[p + 1] & 0xff) << 8) | (in[p + 2] & 0xff);
                String value = new String(in, p + 3, length, StandardCharsets.ISO_8859_1); // the prefix is ASCII
                if (value.startsWith(MOJANG)) {
                    byte[] moved = (host + value.substring(MOJANG.length())).getBytes(StandardCharsets.ISO_8859_1);
                    out.write(1);
                    out.write(moved.length >> 8);
                    out.write(moved.length);
                    out.write(moved, 0, moved.length);
                    changed = true;
                } else {
                    out.write(in, p, 3 + length);
                }
                p += 3 + length;
                continue;
            }
            int size;
            switch (tag) {
                case 7: case 8: case 16: case 19: case 20: size = 2; break;
                case 15: size = 3; break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18: size = 4; break;
                case 5: case 6: size = 8; i++; break; // long and double take two slots
                default: throw new IllegalArgumentException("constant pool tag " + tag);
            }
            out.write(in, p, 1 + size);
            p += 1 + size;
        }
        if (!changed) return null;
        out.write(in, p, in.length - p);
        return out.toByteArray();
    }
}
