package cv.yuhatine.skins.common.config;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Minimal typed view over a YAML file with dotted-path access, defaults and
 * {@code ${ENV_VAR}} substitution for string values (used for credentials).
 *
 * <p>Never logs values of sensitive keys; see {@link LogRedactor}.</p>
 */
public final class YamlConfig {

    private final Map<String, Object> root;

    private YamlConfig(Map<String, Object> root) {
        this.root = root;
    }

    public static YamlConfig empty() {
        return new YamlConfig(new LinkedHashMap<>());
    }

    /** Loads a YAML file; a missing file yields an empty config (defaults apply). */
    public static YamlConfig load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return empty();
        }
        try (InputStream in = Files.newInputStream(file)) {
            LoaderOptions options = new LoaderOptions();
            options.setMaxAliasesForCollections(50);
            Yaml yaml = new Yaml(options);
            Object data = yaml.load(in);
            if (data instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cast = (Map<String, Object>) map;
                return new YamlConfig(cast);
            }
            return empty();
        } catch (IOException | RuntimeException ex) {
            return empty();
        }
    }

    public static YamlConfig of(Map<String, Object> data) {
        return new YamlConfig(new LinkedHashMap<>(data));
    }

    public static YamlConfig loadDefault(InputStream resource, Map<String, Object> defaults) {
        YamlConfig loaded = loadResource(resource);
        YamlConfig defaultsConfig = of(defaults);
        return loaded.isEmpty() ? defaultsConfig : loaded.mergeDefaults(defaults);
    }

    /** Loads a YAML document from a stream (used for bundled i18n resources). */
    public static YamlConfig load(InputStream resource) {
        return loadResource(resource);
    }

    private static YamlConfig loadResource(InputStream resource) {
        if (resource == null) {
            return empty();
        }
        try (InputStream in = resource) {
            LoaderOptions options = new LoaderOptions();
            options.setMaxAliasesForCollections(50);
            Object data = new Yaml(options).load(in);
            if (data instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cast = (Map<String, Object>) map;
                return new YamlConfig(cast);
            }
            return empty();
        } catch (IOException | RuntimeException ex) {
            return empty();
        }
    }

    private YamlConfig mergeDefaults(Map<String, Object> defaults) {
        Map<String, Object> merged = deepCopy(root);
        mergeInto(merged, defaults);
        return new YamlConfig(merged);
    }

    private static void mergeInto(Map<String, Object> target, Map<String, Object> defaults) {
        for (Map.Entry<String, Object> entry : defaults.entrySet()) {
            Object existing = target.get(entry.getKey());
            if (existing instanceof Map<?, ?> existingMap && entry.getValue() instanceof Map<?, ?> defaultsMap) {
                @SuppressWarnings("unchecked")
                Map<String, Object> existingCast = (Map<String, Object>) existingMap;
                @SuppressWarnings("unchecked")
                Map<String, Object> defaultsCast = (Map<String, Object>) defaultsMap;
                Map<String, Object> nested = deepCopy(existingCast);
                mergeInto(nested, defaultsCast);
                target.put(entry.getKey(), nested);
            } else if (!target.containsKey(entry.getKey()) || target.get(entry.getKey()) == null) {
                target.put(entry.getKey(), entry.getValue());
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepCopy(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getValue() instanceof Map<?, ?> nested) {
                copy.put(entry.getKey(), deepCopy((Map<String, Object>) nested));
            } else {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return copy;
    }

    public boolean isEmpty() {
        return root.isEmpty();
    }

    public boolean has(String path) {
        return find(path) != null;
    }

    public String getString(String path, String defaultValue) {
        Object value = find(path);
        if (value == null) {
            return defaultValue;
        }
        return substituteEnv(String.valueOf(value));
    }

    public int getInt(String path, int defaultValue) {
        Object value = find(path);
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? defaultValue : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public long getLong(String path, long defaultValue) {
        Object value = find(path);
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? defaultValue : Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public boolean getBoolean(String path, boolean defaultValue) {
        Object value = find(path);
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value == null ? defaultValue : Boolean.parseBoolean(String.valueOf(value));
    }

    public List<String> getStringList(String path) {
        Object value = find(path);
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null) {
                result.add(substituteEnv(String.valueOf(item)));
            }
        }
        return result;
    }

    public Map<String, Object> getMap(String path) {
        Object value = find(path);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return Collections.unmodifiableMap(result);
        }
        return Map.of();
    }

    @SuppressWarnings("unchecked")
    private Object find(String path) {
        if (path == null || path.isBlank()) {
            return root;
        }
        String[] parts = path.split("\\.");
        Object current = root;
        for (String part : parts) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /**
     * Expands {@code ${VAR}} references from the environment. Unresolved variables
     * are left as-is so the value can be reported (but never logged raw).
     */
    public static String substituteEnv(String value) {
        if (value == null || value.indexOf("${") < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            int start = value.indexOf("${", index);
            if (start < 0) {
                out.append(value, index, value.length());
                break;
            }
            int end = value.indexOf('}', start + 2);
            if (end < 0) {
                out.append(value, index, value.length());
                break;
            }
            out.append(value, index, start);
            String key = value.substring(start + 2, end);
            String resolved = System.getenv(key);
            out.append(resolved != null ? resolved : System.getProperty(key, ""));
            index = end + 1;
        }
        return out.toString();
    }

    public static Properties asProperties(Map<String, Object> values) {
        Properties properties = new Properties();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (entry.getValue() != null) {
                properties.setProperty(entry.getKey(), String.valueOf(entry.getValue()));
            }
        }
        return properties;
    }

    public static String key(String... parts) {
        return String.join(".", parts).toLowerCase(Locale.ROOT);
    }
}
