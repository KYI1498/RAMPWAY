package com.project.rampway.catalog.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.catalog.controller.CameraSettingsController.CameraUpdate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.List;

/** 항구 장비 JSON에서 카메라 설정만 수정하고 다른 장비 설정을 유지합니다. */
@Service
public class CameraSettingsService {
    private static final String CAMERAS = """
            from ports p cross join lateral jsonb_each(case
                when jsonb_typeof(p.equipment_config -> 'cameras') = 'object'
                then p.equipment_config -> 'cameras' else '{}'::jsonb end) c
            where (:port is null or p.id = :port)
            """;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public CameraSettingsService(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public AdminPage<CameraSettings> list(Long portId, int page, int size) {
        long total = jdbc.sql("select count(*) " + CAMERAS).param("port", portId, java.sql.Types.BIGINT)
                .query(Long.class).single();
        var content = jdbc.sql("select p.id, c.key, c.value " + CAMERAS
                        + " order by p.id, c.key limit :size offset :offset")
                .param("port", portId, java.sql.Types.BIGINT).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> view(row.getLong(1), row.getString(2),
                        json.readTree(row.getString(3)))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    @Transactional
    public CameraSettings register(long port, String id, String name, long actor) {
        // Serializes registrations using the same camera ID across different ports.
        jdbc.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:camera, 0))")
                .param("camera", "rampway-camera:" + id).query(Integer.class).single();
        if (!findPorts(id).isEmpty()) {
            throw conflict("CAMERA_ALREADY_EXISTS", "This camera ID is already registered.");
        }
        var equipment = lockPort(port);
        var cameras = cameras(equipment);
        var value = json.createObjectNode();
        value.put("name", name);
        value.put("enabled", false);
        value.put("recognitionEnabled", false);
        cameras.set(id, value);
        save(port, equipment, value, actor);
        return view(port, id, value);
    }

    @Transactional
    public CameraSettings update(String id, CameraUpdate patch, long actor) {
        if ((patch.name() == null && patch.enabled() == null && patch.recognitionEnabled() == null)
                || (patch.name() != null && patch.name().isBlank())) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CAMERA_SETTINGS", "Provide camera settings.");
        }
        var ports = findPorts(id);
        if (ports.isEmpty()) {
            throw missing();
        }
        if (ports.size() != 1) {
            throw conflict("CAMERA_ID_AMBIGUOUS", "The camera ID is registered on more than one port.");
        }
        long port = ports.getFirst();
        var equipment = lockPort(port);
        var node = cameras(equipment).get(id);
        if (!(node instanceof ObjectNode value)) {
            throw conflict("INVALID_CAMERA_CONFIG", "The stored camera settings must be a JSON object.");
        }
        if (patch.name() != null) {
            value.put("name", patch.name().strip());
        }
        if (patch.enabled() != null) {
            value.put("enabled", patch.enabled());
        }
        if (patch.recognitionEnabled() != null) {
            value.put("recognitionEnabled", patch.recognitionEnabled());
        }
        save(port, equipment, value, actor);
        return view(port, id, value);
    }

    private List<Long> findPorts(String id) {
        return jdbc.sql("""
                select id from ports where jsonb_typeof(equipment_config -> 'cameras') = 'object'
                    and jsonb_exists(equipment_config -> 'cameras', :camera) order by id limit 2
                """).param("camera", id).query(Long.class).list();
    }

    private ObjectNode lockPort(long port) {
        return jdbc.sql("select equipment_config from ports where id = :id for update")
                .param("id", port).query((row, index) -> (ObjectNode) json.readTree(row.getString(1)))
                .optional().orElseThrow(CameraSettingsService::missing);
    }

    private ObjectNode cameras(ObjectNode equipment) {
        var node = equipment.get("cameras");
        if (node == null) {
            var created = json.createObjectNode();
            equipment.set("cameras", created);
            return created;
        }
        if (node instanceof ObjectNode object) return object;
        throw conflict("INVALID_CAMERA_CONFIG", "The stored cameras must be a JSON object keyed by camera ID.");
    }

    private void save(long port, ObjectNode equipment, ObjectNode value, long actor) {
        value.put("updatedBy", actor);
        value.put("updatedAt", Instant.now().toString());
        jdbc.sql("update ports set equipment_config = cast(:equipment as jsonb), updated_at = clock_timestamp() where id = :port")
                .param("equipment", equipment.toString()).param("port", port).update();
    }

    private static CameraSettings view(long port, String id, JsonNode value) {
        return new CameraSettings(port, id, value.path("name").asString(id), value.path("enabled").asBoolean(false),
                value.path("recognitionEnabled").asBoolean(false));
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Port or camera not found.");
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }

    public record CameraSettings(long portId, String cameraId, String name, boolean enabled, boolean recognitionEnabled) {}
}
