package dev.muggel.wake.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class FileUpdate {
    private static final String NAME = "(?<name> *(?:[^\\s-][^#]*?:(?= |$))?)"; // "  obu: true # note" -> "  obu:"
    private static final String VALUE = "(?<value>\\s*(?:\"(?:\\\\.|[^\"\\\\])*+\"|'[^']*'|(?!#).*?))"; // " true"
    private static final String NOTE = "(?<note>(?:\\s+#.*)?)"; // " # note"
    private static final Pattern LINE = Pattern.compile("(?!\\s*(?:#|$))" + NAME + VALUE + NOTE);

    private FileUpdate() {}

    // different from oldDefaults = changed by the admin
    public static String update(String current, String oldDefaults, String newDefaults) {
        List<Option> options = read(current);
        List<Option> oldOptions = read(oldDefaults);
        List<Option> newOptions = read(newDefaults);
        int next = 0;
        for (Option option : newOptions) {
            int index = find(options, option.path);
            int oldIndex = find(oldOptions, option.path);
            if (index >= 0 && oldIndex >= 0) {
                options.set(index, options.get(index).update(oldOptions.get(oldIndex), option));
            } else if (index < 0 && oldIndex < 0) {
                index = add(options, option, next);
            }
            next = index < 0 ? next : index + 1;
        }
        oldOptions.stream().filter(old -> find(newOptions, old.path) < 0).forEach(old -> remove(options, old.path));
        String updated = String.join("\n", options.stream().flatMap(Option::lines).toList()) + (current.endsWith("\n") ? "\n" : "");
        if (!paths(read(updated)).equals(paths(options))) {
            throw new IllegalArgumentException("the options have to be indented with two spaces");
        }
        return updated;
    }

    private static int add(List<Option> options, Option option, int position) {
        int parent = find(options, option.parent());
        if (parent < 0 || !options.get(parent).value.isBlank()) {
            return -1;
        }
        while (options.get(position).depth() > option.depth()) {
            position++;
        }
        options.add(position, option);
        return position;
    }

    // comments above an empty line stay, they don't belong to the option
    private static void remove(List<Option> options, String path) {
        for (int i = options.size() - 1; i >= 0; i--) {
            if ((options.get(i).path + ".").startsWith(path + ".")) {
                List<String> comments = options.remove(i).comments;
                int emptyLine = comments.lastIndexOf("");
                if (emptyLine > 0) {
                    options.get(i).comments.addAll(0, comments.subList(0, emptyLine + 1));
                }
            }
        }
    }

    // comments at the end of the file go into an option without a name
    private static List<Option> read(String text) {
        List<Option> options = new ArrayList<>();
        List<String> comments = new ArrayList<>();
        for (String line : text.replace("\uFEFF", "").lines().map(String::stripTrailing).toList()) {
            Matcher parts = LINE.matcher(line);
            if (!parts.matches() || options.isEmpty() && parts.group("name").isBlank()) {
                comments.add(line);
                continue;
            }
            String name = parts.group("name");
            if (name.isBlank() || !options.isEmpty() && options.getLast().isListAbove(name)) {
                comments.add(line);
                options.add(options.removeLast().append(comments));
                comments = new ArrayList<>();
                continue;
            }
            String parent = options.reversed().stream()
                    .filter(option -> option.indent().length() < name.indexOf(name.strip())).findFirst().map(option -> option.path + ".").orElse("");
            options.add(new Option(parent + name.replaceAll("[\\s\"':]", ""), name, parts.group("value"), parts.group("note"), comments));
            comments = new ArrayList<>();
        }
        options.add(new Option("", "", "", "", comments));
        return options;
    }

    private static int find(List<Option> options, String path) {
        return paths(options).indexOf(path);
    }

    private static List<String> paths(List<Option> options) {
        return options.stream().map(Option::path).toList();
    }

    private record Option(String path, String name, String value, String note, List<String> comments) {
        private Option update(Option oldOption, Option newOption) {
            return new Option(path, name,
                    value.strip().equals(oldOption.value.strip()) ? newOption.value : value,
                    note.strip().equals(oldOption.note.strip()) ? newOption.note : note,
                    comments.equals(oldOption.comments) ? newOption.comments : comments);
        }

        private Option append(List<String> lines) {
            return new Option(path, name, value + note + "\n" + String.join("\n", lines), "", comments);
        }

        private Stream<String> lines() {
            return Stream.concat(comments.stream(), path.isEmpty() ? Stream.empty() : Stream.of(name + value + note));
        }

        // a list and everything in it is one value
        private boolean isListAbove(String next) {
            return value.contains("\n") && next.indexOf(next.strip()) > indent().length();
        }

        private String indent() {
            return name.substring(0, name.length() - name.stripLeading().length());
        }

        private String parent() {
            return path.substring(0, Math.max(path.lastIndexOf('.'), 0));
        }

        private int depth() {
            return path.length() - path.replace(".", "").length();
        }
    }
}