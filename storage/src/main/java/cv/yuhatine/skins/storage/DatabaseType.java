package cv.yuhatine.skins.storage;

import java.util.Locale;

public enum DatabaseType {
    SQLITE("sqlite", "org.sqlite.JDBC"),
    MYSQL("mysql", "com.mysql.cj.jdbc.Driver"),
    POSTGRESQL("postgresql", "org.postgresql.Driver");

    private final String id;
    private final String driverClass;

    DatabaseType(String id, String driverClass) {
        this.id = id;
        this.driverClass = driverClass;
    }

    public String id() {
        return id;
    }

    public String driverClass() {
        return driverClass;
    }

    public static DatabaseType parse(String raw, DatabaseType fallback) {
        if (raw == null) {
            return fallback;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("postgres") || normalized.equals("pg")) {
            return POSTGRESQL;
        }
        for (DatabaseType type : values()) {
            if (type.id.equals(normalized)) {
                return type;
            }
        }
        return fallback;
    }
}
