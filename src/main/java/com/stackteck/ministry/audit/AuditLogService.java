package com.stackteck.ministry.audit;

import com.stackteck.ministry.auth.User;
import java.util.Iterator;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;

@Service
public class AuditLogService {

    private final JdbcTemplate jdbcTemplate;

    public AuditLogService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(
            User user,
            String action,
            String entity,
            Long entityId,
            Map<String, Object> details,
            String ipAddress
    ) {
        String serializedDetails = toJson(details);
        jdbcTemplate.update("""
                INSERT INTO audit_log (
                    user_id, action, entity, entity_id, details, ip_address, created_at
                ) VALUES (?, ?, ?, ?, CAST(? AS JSON), ?, CURRENT_TIMESTAMP)
                """,
                user.getId(),
                action,
                entity,
                entityId,
                serializedDetails,
                ipAddress
        );
    }

    private static String toJson(Object value) {
        StringBuilder json = new StringBuilder();
        appendJson(json, value);
        return json.toString();
    }

    private static void appendJson(StringBuilder json, Object value) {
        if (value == null) {
            json.append("null");
        } else if (value instanceof String text) {
            appendQuoted(json, text);
        } else if (value instanceof Number || value instanceof Boolean) {
            json.append(value);
        } else if (value instanceof Map<?, ?> map) {
            json.append('{');
            Iterator<? extends Map.Entry<?, ?>> entries = map.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry<?, ?> entry = entries.next();
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalArgumentException("Audit detail keys must be strings");
                }
                appendQuoted(json, key);
                json.append(':');
                appendJson(json, entry.getValue());
                if (entries.hasNext()) {
                    json.append(',');
                }
            }
            json.append('}');
        } else {
            throw new IllegalArgumentException(
                    "Unsupported audit detail value: " + value.getClass().getName()
            );
        }
    }

    private static void appendQuoted(StringBuilder json, String value) {
        json.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < 0x20) {
                        json.append(String.format("\\u%04x", (int) character));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        json.append('"');
    }
}
