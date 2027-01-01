package dev.muggel.wake.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LanguageTest {
    private static Language language(String yaml) throws Exception {
        YamlConfiguration file = new YamlConfiguration();
        file.loadFromString(yaml);
        file.addDefault("colors.muted", "#000001");
        file.addDefault("templates.prefix", "Wake ");
        file.addDefault("bye", "<prefix><muted>Bye");
        file.options().copyDefaults(true);
        Language language = new Language();
        language.load(file);
        return language;
    }

    @Test
    void usesColorsAndTemplates() throws Exception {
        Language language = language("""
                colors: {accent: '#123456', my-blue2: '#654321', white: '#FFF'}
                templates: {title: '<color:$accent>-- {text}'}
                hello: <accent>Hello
                headline: <title:'Hello'>
                own: <color:$my-blue2>Hello
                short: <color:$white>Hello
                price: 5$ or $10 or $nothing
                """);
        assertEquals(Component.text("Hello", TextColor.color(0x123456)), language.text("hello"));
        assertEquals(Component.text("-- Hello", TextColor.color(0x123456)), language.text("headline"));
        assertEquals(Component.text("Hello", TextColor.color(0x654321)), language.text("own"));
        assertEquals(Component.text("Hello", TextColor.color(0xFFFFFF)), language.text("short"));
        assertEquals(Component.text("5$ or $10 or $nothing"), language.text("price"));
    }

    @Test
    void keepsInsertedTextPlain() throws Exception {
        Language language = language("colors: {accent: '#123456'}\nhello: Hello {name}");
        assertEquals(Component.text("Hello <accent><red>$accent{name}"), language.text("hello", Placeholder.unparsed("name", "<accent><red>$accent{name}")));
    }

    @Test
    void fallsBackToDefaults() throws Exception {
        assertEquals(Component.text("Wake ").append(Component.text("Bye", TextColor.color(1))), language("").text("bye"));
    }

    @Test
    void refusesWrongColors() {
        assertThrows(IllegalArgumentException.class, () -> language("colors: {accent: blue-ish}"));
        assertThrows(IllegalArgumentException.class, () -> language("colors: {accent: '#33B5FF80'}"));
        assertThrows(IllegalArgumentException.class, () -> language("colors: blue"));
    }

    @Test
    void refusesTextsWithoutQuotes() {
        assertThrows(IllegalArgumentException.class, () -> language("bye: {name}"));
        assertThrows(IllegalArgumentException.class, () -> language("bye: no"));
    }

    @Test
    void refusesSectionSigns() {
        assertThrows(IllegalArgumentException.class, () -> language("hello: §cHello"));
    }

    @Test
    void refusesTemplatesInsideThemselves() {
        assertThrows(IllegalArgumentException.class, () -> language("templates: {muted: '<prefix><muted>'}"));
    }
}