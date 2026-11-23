package com.skyeshade.skyesight;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.freeze.FreezingArchRule;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.INTERFACES;
import static com.tngtech.archunit.lang.conditions.ArchPredicates.are;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

/**
 * Structure rules for the mod's own classes (main source set only; tests and the dev-only bridge source set are
 * not analysed). Rules that would need a large refactor are frozen: their current violations are recorded in
 * src/test/resources/archunit_store and only new ones fail.
 */
@AnalyzeClasses(packages = "com.skyeshade.skyesight",
        importOptions = {ImportOption.DoNotIncludeTests.class, ArchitectureTest.MainSourceSetOnly.class})
class ArchitectureTest {
    static final class MainSourceSetOnly implements ImportOption {
        @Override public boolean includes(com.tngtech.archunit.core.importer.Location location) {
            return !location.contains("/devbridge/");
        }
    }

    private static final String ROOT = "com.skyeshade.skyesight";

    /**
     * A dedicated server never has the client classes, so anything it can load must not reference them. The mixin
     * config plugin (mixin/SkyesightMixinPlugin) needs no exception: it only compares class names as strings.
     */
    @ArchTest
    static final ArchRule common_code_does_not_depend_on_client_code = noClasses()
            .that().resideOutsideOfPackages(ROOT + ".client..", ROOT + ".api.client..", ROOT + ".mixin.client..")
            .should().dependOnClassesThat().resideInAnyPackage("net.minecraft.client..", "com.mojang.blaze3d..",
                    ROOT + ".client..", ROOT + ".api.client..", ROOT + ".mixin.client..")
            .because("the dedicated server must never load client classes");

    private static final Set<String> API_TYPE_PREFIXES = Set.of(ROOT + ".api.", "java.", "net.minecraft.",
            "com.mojang.", "org.joml.");

    private static boolean apiVisibleType(JavaClass type) {
        var base = type.getBaseComponentType();
        if (base.isPrimitive()) return true;
        String name = base.getName();
        return API_TYPE_PREFIXES.stream().anyMatch(name::startsWith);
    }

    private static final ArchCondition<JavaClass> EXPOSE_ONLY_API_TYPES =
            new ArchCondition<>("expose only API, JDK, Minecraft, Mojang and JOML types") {
                @Override public void check(JavaClass api, ConditionEvents events) {
                    var exposed = new ArrayList<Exposure>();
                    api.getRawSuperclass().ifPresent(s -> exposed.add(new Exposure(api.getName() + " extends", s)));
                    api.getRawInterfaces().forEach(i -> exposed.add(new Exposure(api.getName() + " implements", i)));
                    for (JavaMember member : api.getMembers()) {
                        if (!member.getModifiers().contains(JavaModifier.PUBLIC)
                                && !member.getModifiers().contains(JavaModifier.PROTECTED)) continue;
                        if (member.getModifiers().contains(JavaModifier.SYNTHETIC)) continue;
                        List<JavaType> types = new ArrayList<>();
                        if (member instanceof com.tngtech.archunit.core.domain.JavaField field) types.add(field.getType());
                        if (member instanceof JavaCodeUnit unit) {
                            types.add(unit.getReturnType());
                            types.addAll(unit.getParameterTypes());
                        }
                        for (var type : types)
                            for (var raw : type.getAllInvolvedRawTypes())
                                exposed.add(new Exposure(member.getFullName(), raw));
                    }
                    for (var e : exposed)
                        if (!apiVisibleType(e.type))
                            events.add(SimpleConditionEvent.violated(api, e.where + " exposes " + e.type.getName()));
                }
            };

    private record Exposure(String where, JavaClass type) {}

    @ArchTest
    static final ArchRule public_api_does_not_leak_internals = classes()
            .that().resideInAPackage(ROOT + ".api..").and().arePublic()
            .should(EXPOSE_ONLY_API_TYPES)
            .because("API users compile against api/ only; method bodies may still use internals");

    private static final DescribedPredicate<JavaClass> MIXIN_CLASSES =
            DescribedPredicate.describe("mixin classes", c -> c.isAnnotatedWith(Mixin.class));

    @ArchTest
    static final ArchRule mixins_live_in_the_mixin_package = classes()
            .that(are(MIXIN_CLASSES)).should().resideInAPackage(ROOT + ".mixin..");

    @ArchTest
    static final ArchRule only_accessor_and_invoker_mixins_are_referenced = noClasses()
            .that().resideOutsideOfPackage(ROOT + ".mixin..")
            .should().dependOnClassesThat(are(MIXIN_CLASSES.and(DescribedPredicate.not(INTERFACES))))
            .because("a mixin class body is merged into its target; only accessor/invoker interfaces are callable");

    @ArchTest
    static final ArchRule payloads_are_named_and_live_in_network = classes()
            .that().implement(CustomPacketPayload.class)
            .should().haveSimpleNameEndingWith("Payload").andShould().resideInAPackage(ROOT + ".network..");

    @ArchTest
    static final ArchRule no_standard_streams_or_print_stack_trace = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
            .because("use Skyesight.LOGGER");

    /**
     * Each dependency between two top-level packages (api, client, server, network, portal, mixin, command, ...) that
     * lies on a cycle is one violation, named by the two packages only. ArchUnit's own cycle report lists every
     * class-level dependency on the cycle, so any unrelated edit inside an existing cycle would look like a new
     * violation of a frozen baseline; package edges stay stable until a cycle actually grows or shrinks.
     */
    private static final ArchCondition<JavaClass> NOT_SIT_ON_A_PACKAGE_CYCLE =
            new ArchCondition<>("not sit on a dependency cycle between top-level packages") {
                private final Map<String, Set<String>> edges = new TreeMap<>();
                private final Map<String, JavaClass> witness = new HashMap<>();

                @Override public void init(Collection<JavaClass> all) {
                    edges.clear(); witness.clear();
                    for (var origin : all) {
                        String from = topLevel(origin);
                        if (from == null) continue;
                        for (var dependency : origin.getDirectDependenciesFromSelf()) {
                            String to = topLevel(dependency.getTargetClass());
                            if (to == null || to.equals(from)) continue;
                            edges.computeIfAbsent(from, k -> new TreeSet<>()).add(to);
                            witness.putIfAbsent(from + "->" + to, origin);
                        }
                    }
                }

                @Override public void check(JavaClass item, ConditionEvents events) {}

                @Override public void finish(ConditionEvents events) {
                    edges.forEach((from, targets) -> targets.forEach(to -> {
                        if (reaches(to, from))
                            events.add(SimpleConditionEvent.violated(witness.get(from + "->" + to),
                                    "package " + from + " depends on " + to + ", which depends back on " + from));
                    }));
                }

                private boolean reaches(String start, String goal) {
                    var seen = new HashSet<String>();
                    var todo = new ArrayDeque<String>(List.of(start));
                    while (!todo.isEmpty()) {
                        var next = todo.pop();
                        if (next.equals(goal)) return true;
                        if (seen.add(next)) todo.addAll(edges.getOrDefault(next, Set.of()));
                    }
                    return false;
                }
            };

    /** First package segment below the mod root, or null for classes outside it or directly in it. */
    private static String topLevel(JavaClass type) {
        String name = type.getBaseComponentType().getPackageName();
        if (!name.startsWith(ROOT + ".")) return null;
        String rest = name.substring(ROOT.length() + 1);
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }

    @ArchTest
    static final ArchRule top_level_packages_are_free_of_cycles = FreezingArchRule.freeze(
            classes().should(NOT_SIT_ON_A_PACKAGE_CYCLE));
}
