package demo;

import java.util.Objects;

/**
 * Minimal Java example illustrating entry guards, helper guards, and conditional throws.
 */
public final class LinkPermissionDemo {

    private final String name;
    private final String actions;

    public LinkPermissionDemo(String name, String actions) {
        Objects.requireNonNull(name, "name must not be null");
        checkName(name);
        if (actions != null && !actions.isEmpty()) {
            throw new IllegalArgumentException("actions: " + actions);
        }
        this.name = name;
        this.actions = actions == null ? "" : actions;
    }

    private static void checkName(String name) {
        if (!name.equals("hard") && !name.equals("symbolic")) {
            throw new IllegalArgumentException("name: " + name);
        }
    }

    public String summary() {
        return name + ":" + actions;
    }
}
