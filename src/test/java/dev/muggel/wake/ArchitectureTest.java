package dev.muggel.wake;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import dev.muggel.wake.core.Database;
import dev.muggel.wake.core.Language;
import dev.muggel.wake.core.RootCommand;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Entity;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@SuppressWarnings({"unused", "UnstableApiUsage"})
@AnalyzeClasses(packages = "dev.muggel.wake", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest
    static final ArchRule sharedCodeKnowsNoFeature = noClasses().that().resideInAPackage("..wake.core..")
            .should().dependOnClassesThat(describe("belong to a feature or OBU", type ->
                    type.getPackageName().startsWith("dev.muggel.wake") && !type.getPackageName().startsWith("dev.muggel.wake.core")
                            || type.getPackageName().startsWith("io.github.openboatutils")));

    @ArchTest
    static final ArchRule featuresNeedEachOtherInOneDirection = slices().matching("dev.muggel.wake.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule onlyRootCommandRegistersCommands = noClasses().that().areNotAssignableTo(RootCommand.class)
            .should().accessField(LifecycleEvents.class, "COMMANDS")
            .orShould().callMethodWhere(describe("Commands.register", call ->
                    call.getTargetOwner().isEquivalentTo(Commands.class) && call.getName().startsWith("register")));

    @ArchTest
    static final ArchRule onlyLanguageWritesTexts = noClasses().that().areNotAssignableTo(Language.class)
            .should().dependOnClassesThat().areAssignableTo(MiniMessage.class)
            .orShould().callMethodWhere(describe("Component.text or Placeholder.parsed", call ->
                    call.getTargetOwner().isEquivalentTo(Component.class) && call.getName().equals("text")
                            || call.getTargetOwner().isEquivalentTo(Placeholder.class) && call.getName().equals("parsed")))
            .orShould().callMethodWhere(describe("send a String", call ->
                    call.getTargetOwner().getPackageName().startsWith("org.bukkit") && call.getName().startsWith("send")
                            && call.getTarget().getRawParameterTypes().stream().limit(1).anyMatch(type -> type.isEquivalentTo(String.class))));

    @ArchTest
    static final ArchRule databaseThreadNeverTouchesBukkit = noClasses().that().belongToAnyOf(Database.class)
            .should().dependOnClassesThat().resideInAPackage("org.bukkit..");

    @ArchTest
    static final ArchRule onlyThePaperApi = noClasses()
            .should().dependOnClassesThat().resideInAnyPackage("net.minecraft..", "org.bukkit.craftbukkit..");

    @ArchTest
    static final ArchRule fieldsHoldUuidsInsteadOfEntities = noFields().should(ArchCondition.from(describe("hold entities", field ->
            field.getType().getAllInvolvedRawTypes().stream().anyMatch(type -> type.isAssignableTo(Entity.class)))));
}