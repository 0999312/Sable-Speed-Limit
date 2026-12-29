package dev.sablespeedlimit.dimension;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** 只允许整字段通配。所有规则按 OR 合并，与顺序和重复次数无关。 */
public record DimensionFilter(Mode mode, Set<String> patterns) {
    public enum Mode { NONE, BLACKLIST, WHITELIST }

    private static final String NAMESPACE = "[a-z0-9_.-]+";
    private static final String PATH = "[a-z0-9_./-]+";
    private static final Pattern ID = Pattern.compile(NAMESPACE + ":" + PATH);
    private static final Pattern RULE = Pattern.compile("(?:" + NAMESPACE + "|[*]):(?:" + PATH + "|[*])");

    public DimensionFilter {
        Objects.requireNonNull(mode);
        patterns = Set.copyOf(patterns);
        for (String pattern : patterns) {
            if (!isValidPattern(pattern)) {
                throw new IllegalArgumentException("Invalid dimension pattern: " + pattern);
            }
        }
    }

    public static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static boolean isValidPattern(Object pattern) {
        return pattern instanceof String text && RULE.matcher(text).matches();
    }

    public boolean allows(String id) {
        if (!isValidId(id)) {
            return false;
        }
        if (mode == Mode.NONE) {
            return true;
        }
        int colon = id.indexOf(':');
        boolean matched = patterns.contains("*:*") || patterns.contains(id)
                || patterns.contains(id.substring(0, colon + 1) + "*")
                || patterns.contains("*" + id.substring(colon));
        return mode == Mode.WHITELIST ? matched : !matched;
    }
}
