package ing.prometheusreengineer.minecraft.polyplus.verity;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.injection.selectors.InvalidSelectorException;
import org.spongepowered.asm.mixin.injection.selectors.TargetSelector;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks every mixin against the PolyPlus build in {@code lib/polyplus.mock.jar} without starting a game: each
 * method an injector names exists in its target, each {@code INVOKE} it injects at is really called there, and each
 * {@code @Shadow} and {@code @Overwrite} matches. CI also downloads the release's build for every Minecraft version into
 * {@code lib/builds}, and each injector's methods must exist in every one of them. A PolyPlus update that renames
 * something (including the hash Kotlin adds to a function returning a {@code Result}) fails here first; Verity then
 * checks the builds in game.
 */
class MixinTargetsTest {
    private static final ClassLoader LOADER = MixinTargetsTest.class.getClassLoader();
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MODIFY_ARG = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final List<String> INJECTORS = Arrays.asList(INJECT, MODIFY_ARG,
            "Lorg/spongepowered/asm/mixin/injection/Redirect;", "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;", "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;");

    private static ClassNode read(String className) throws IOException {
        InputStream in = LOADER.getResourceAsStream(className.replace('.', '/') + ".class");
        assertNotNull(in, className + " not on the classpath");
        try {
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        } finally {
            in.close();
        }
    }

    @Test
    void theConfigListsEveryMixin() throws IOException {
        // sorted: the config's order doesn't matter to Mixin, and IDEs sort JSON arrays
        List<String> mixins = new ArrayList<>(VerityChecks.mixinClasses(LOADER));
        Collections.sort(mixins);
        String pkg = "ing.prometheusreengineer.minecraft.polyplus.mixin.org.polyfrost.polyplus.client.";
        assertEquals(Arrays.asList(
                pkg + "MixinPolyPlusClient",
                pkg + "cosmetics.MixinCosmeticCatalog",
                pkg + "network.http.responses.MixinCosmeticList",
                pkg + "network.http.responses.MixinPlayerCosmetics",
                pkg + "network.websocket.MixinPolyConnection"),
                mixins);
    }

    @Test
    void eachMixinTargetsThePolyPlusClassItsPackageMirrors() throws IOException {
        for (String mixin : VerityChecks.mixinClasses(LOADER)) {
            Set<String> targets = VerityChecks.targetsOf(LOADER, mixin);
            String mirrored = mixin.substring("ing.prometheusreengineer.minecraft.polyplus.mixin.".length()).replace(".Mixin", ".");
            assertEquals(Collections.singleton(mirrored), targets, mixin);
        }
    }

    @TestFactory
    List<DynamicTest> everyInjectionPointExistsInPolyPlus() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        for (final String mixin : VerityChecks.mixinClasses(LOADER)) {
            final ClassNode mixinNode = read(mixin);
            for (final String target : VerityChecks.targetsOf(LOADER, mixin)) {
                final ClassNode targetNode = read(target);
                for (final MethodNode handler : mixinNode.methods) {
                    for (final AnnotationNode a : annotations(handler.invisibleAnnotations, handler.visibleAnnotations)) {
                        String label = simple(mixin) + "." + handler.name + " -> " + simple(target);
                        if (INJECTORS.contains(a.desc)) {
                            tests.add(DynamicTest.dynamicTest(label, () -> checkInjector(a, targetNode)));
                        } else if (OVERWRITE.equals(a.desc)) {
                            tests.add(DynamicTest.dynamicTest(label + " (overwrite)", () -> {
                                assertNotNull(find(targetNode, handler.name, handler.desc),
                                        "no " + handler.name + handler.desc + " to overwrite in " + target);
                            }));
                        } else if (SHADOW.equals(a.desc)) {
                            tests.add(DynamicTest.dynamicTest(label + " (shadow)", () -> {
                                assertNotNull(find(targetNode, handler.name, handler.desc),
                                        "no " + handler.name + handler.desc + " to shadow in " + target);
                            }));
                        }
                    }
                }
                for (final FieldNode field : mixinNode.fields) {
                    for (AnnotationNode a : annotations(field.invisibleAnnotations, field.visibleAnnotations)) {
                        if (!SHADOW.equals(a.desc)) continue;
                        tests.add(DynamicTest.dynamicTest(simple(mixin) + "." + field.name + " (shadow field)", () -> {
                            FieldNode found = null;
                            for (FieldNode f : targetNode.fields) if (f.name.equals(field.name)) found = f;
                            assertNotNull(found, "no field " + field.name + " in " + target);
                            assertEquals(field.desc, found.desc, "type of " + field.name);
                        }));
                    }
                }
            }
        }
        assertFalse(tests.isEmpty());
        return tests;
    }

    private static void checkInjector(AnnotationNode injector, ClassNode target) {
        List<String> methods = stringList(value(injector, "method"));
        assertFalse(methods.isEmpty(), "the injector names no method");
        for (String method : methods) {
            // What Mixin does with it in game: a name Mixin refuses (Kotlin's 'name-hash') fails there, not here.
            assertDoesNotThrow(() -> TargetSelector.parseAndValidate(method, null), "Mixin refuses the selector " + method);
            List<MethodNode> matches = resolve(target, method);
            assertFalse(matches.isEmpty(), "no method " + method + " in " + target.name);
            if (method.startsWith("/")) assertEquals(1, matches.size(), "the regex " + method + " matches " + matches.size() + " methods");
            for (Object at : list(value(injector, "at"))) {
                AnnotationNode atNode = (AnnotationNode) at;
                if (!"INVOKE".equals(value(atNode, "value"))) continue;
                String invoke = (String) value(atNode, "target");
                assertNotNull(invoke, "@At(INVOKE) without a target");
                checkInvokeTargetExists(invoke);
                for (MethodNode m : matches) {
                    assertTrue(calls(m, invoke), target.name + "." + m.name + m.desc + " never calls " + invoke);
                }
            }
        }
    }

    /** {@code Lowner;name(desc)ret} exists. */
    private static void checkInvokeTargetExists(String invoke) {
        int semi = invoke.indexOf(';');
        String owner = invoke.substring(1, semi);
        String nameAndDesc = invoke.substring(semi + 1);
        int paren = nameAndDesc.indexOf('(');
        try {
            assertNotNull(find(read(owner), nameAndDesc.substring(0, paren), nameAndDesc.substring(paren)),
                    "no " + nameAndDesc + " in " + owner);
        } catch (IOException e) {
            fail("cannot read " + owner, e);
        }
    }

    private static boolean calls(MethodNode method, String invoke) {
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (!(insn instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) insn;
            if (invoke.equals("L" + call.owner + ";" + call.name + call.desc)) return true;
        }
        return false;
    }

    /** Mixin's method selector: {@code name}, {@code name(desc)ret}, or a regex on the name, {@code /regex/}. */
    private static List<MethodNode> resolve(ClassNode target, String selector) {
        if (selector.length() > 1 && selector.startsWith("/") && selector.endsWith("/")) {
            Pattern regex = Pattern.compile(selector.substring(1, selector.length() - 1));
            List<MethodNode> found = new ArrayList<>();
            for (MethodNode m : target.methods) if (regex.matcher(m.name).find()) found.add(m);
            return found;
        }
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        List<MethodNode> found = new ArrayList<>();
        for (MethodNode m : target.methods) {
            if (m.name.equals(name) && (desc == null || m.desc.equals(desc))) found.add(m);
        }
        return found;
    }

    private static MethodNode find(ClassNode target, String name, String desc) {
        for (MethodNode m : target.methods) if (m.name.equals(name) && m.desc.equals(desc)) return m;
        return null;
    }

    @SafeVarargs
    private static List<AnnotationNode> annotations(List<AnnotationNode>... lists) {
        List<AnnotationNode> all = new ArrayList<>();
        for (List<AnnotationNode> l : lists) if (l != null) all.addAll(l);
        return all;
    }

    private static Object value(AnnotationNode a, String key) {
        if (a.values == null) return null;
        for (int i = 0; i < a.values.size(); i += 2) {
            if (key.equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                // enums come as {descriptor, name}
                if (v instanceof String[]) return ((String[]) v)[1];
                return v;
            }
        }
        return null;
    }

    private static List<?> list(Object v) {
        if (v == null) return Collections.emptyList();
        return v instanceof List ? (List<?>) v : Collections.singletonList(v);
    }

    private static List<String> stringList(Object v) {
        List<String> out = new ArrayList<>();
        for (Object o : list(v)) out.add((String) o);
        return out;
    }

    private static String simple(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    /** Every PolyPlus build CI downloaded: one per Minecraft version of the latest release. */
    @TestFactory
    List<DynamicTest> everyInjectedMethodExistsInEveryBuild() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        File[] builds = new File(System.getProperty("prometheus.builds", "lib/builds")).listFiles((dir, name) -> name.endsWith(".jar"));
        if (builds == null || builds.length == 0) {
            tests.add(DynamicTest.dynamicTest("no builds in lib/builds (CI downloads them)", () -> {}));
            return tests;
        }
        for (final File build : builds) {
            for (final String mixin : VerityChecks.mixinClasses(LOADER)) {
                final ClassNode mixinNode = read(mixin);
                for (final String target : VerityChecks.targetsOf(LOADER, mixin)) {
                    for (final MethodNode handler : mixinNode.methods) {
                        for (final AnnotationNode a : annotations(handler.invisibleAnnotations, handler.visibleAnnotations)) {
                            if (!INJECTORS.contains(a.desc)) continue;
                            tests.add(DynamicTest.dynamicTest(build.getName() + ": " + simple(mixin) + "." + handler.name, () -> {
                                ClassNode targetNode = read(build, target);
                                for (String method : stringList(value(a, "method"))) {
                                    assertFalse(resolve(targetNode, method).isEmpty(), "no method " + method + " in " + target);
                                }
                            }));
                        }
                    }
                }
            }
        }
        return tests;
    }

    private static ClassNode read(File jar, String className) throws IOException {
        try (ZipFile zip = new ZipFile(jar)) {
            ZipEntry entry = zip.getEntry(className.replace('.', '/') + ".class");
            assertNotNull(entry, className + " not in " + jar.getName());
            try (InputStream in = zip.getInputStream(entry)) {
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                return node;
            }
        }
    }

    @Test
    void theHelperSpotsAMissingMethod() throws IOException {
        // Guards the check itself: a method that isn't there must not count as found.
        ClassNode list = read("org.polyfrost.polyplus.client.network.http.responses.CosmeticList");
        assertTrue(resolve(list, "noSuchMethod").isEmpty());
        assertTrue(resolve(list, "getContents()Lno/Such;").isEmpty(), "a selector's descriptor must match too");
        assertFalse(resolve(list, "getContents").isEmpty());
        assertFalse(resolve(list, "/^getContents$/").isEmpty());
        assertTrue(resolve(list, "/^getContent$/").isEmpty(), "a regex selector must match the whole name when anchored");
        // The rule the game enforced: Kotlin's hashed names only work as regex selectors.
        assertThrows(InvalidSelectorException.class, () -> TargetSelector.parseAndValidate("setEquipped-gIAlu-s", null));
        assertDoesNotThrow(() -> TargetSelector.parseAndValidate("/^setEquipped-gIAlu-s$/", null));
        for (MethodNode m : resolve(list, "getContents")) assertFalse(calls(m, "Ljava/lang/Object;noSuchMethod()V"));
    }
}
