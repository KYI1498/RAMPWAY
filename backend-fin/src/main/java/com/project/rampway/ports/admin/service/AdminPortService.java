package com.project.rampway.ports.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.ports.admin.dto.PortDto;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.ports.repository.PortRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.util.Set;

// 항구 정보와 계근기·대기장 장비 설정을 등록·변경한다.
@Service("adminPortService")
@Transactional(readOnly = true)
public class AdminPortService {
    private static final Set<String> WRITABLE =
            Set.of(
                    "portCode",
                    "name",
                    "address",
                    "latitude",
                    "longitude",
                    "phoneNumber",
                    "description",
                    "status",
                    "equipmentConfig");
    private final PortRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminPortService(
            PortRepository repository, JpaJson json, tools.jackson.databind.ObjectMapper mapper) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 항구 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 항구 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 항구 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(PortDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 항구 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @Transactional
    public JsonNode write(Long id, JsonNode input) {
        if (!input.isObject()
                || input.isEmpty()
                || input.properties().stream()
                        .anyMatch(field -> !WRITABLE.contains(field.getKey()))) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "INVALID_CATALOG_INPUT", "등록·수정할 항목을 확인해 주세요.");
        }
        Port entity =
                id == null
                        ? Port.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        if (input.has("portCode"))
            entity.setPortCode(
                    input.get("portCode").isNull() ? null : input.get("portCode").asString());
        if (input.has("name"))
            entity.setName(input.get("name").isNull() ? null : input.get("name").asString());
        if (input.has("address"))
            entity.setAddress(
                    input.get("address").isNull() ? null : input.get("address").asString());
        if (input.has("latitude"))
            entity.setLatitude(
                    input.get("latitude").isNull() ? null : input.get("latitude").decimalValue());
        if (input.has("longitude"))
            entity.setLongitude(
                    input.get("longitude").isNull() ? null : input.get("longitude").decimalValue());
        if (input.has("phoneNumber"))
            entity.setPhoneNumber(
                    input.get("phoneNumber").isNull() ? null : input.get("phoneNumber").asString());
        if (input.has("description"))
            entity.setDescription(
                    input.get("description").isNull() ? null : input.get("description").asString());
        if (input.has("status"))
            entity.setStatus(input.get("status").isNull() ? null : input.get("status").asString());
        if (input.has("equipmentConfig"))
            entity.setEquipmentConfig(
                    input.get("equipmentConfig").isNull()
                            ? null
                            : json.persist(input.get("equipmentConfig")));
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
