package com.project.rampway.vessels.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.vessels.admin.dto.VesselDto;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.vessels.repository.VesselRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;

// 선박 제원, 적재 한도 및 장비 설정을 관리한다.
@Service("adminVesselService")
@Transactional(readOnly = true)
public class AdminVesselService {

    // 관리자 등록 및 수정 요청에서 허용하는 필드
    private static final Set<String> WRITABLE = Set.of(
            "vesselCode",
            "name",
            "registrationNumber",
            "vesselType",
            "operatorName",
            "lengthMm",
            "widthMm",
            "grossTonnage",
            "maxPassengers",
            "maxVehicles",
            "maxVehicleWeightKg",
            "maxTotalLoadKg",
            "description",
            "imageUrl",
            "status",
            "onlineWeightRatio",
            "equipmentConfig"
    );

    private final VesselRepository repository;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public AdminVesselService(
            VesselRepository repository,
            JpaJson json,
            ObjectMapper mapper
    ) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 선박 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(
                        PageRequest.of(page, size, Sort.by("id"))
                ).map(json::view)
        );
    }

    // 선박 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(
                repository.findById(id)
                        .orElseThrow(this::missing)
        );
    }

    // 선박 등록 요청을 처리한다.
    @Transactional
    public JsonNode create(VesselDto.Write input) {

        ObjectNode fields = mapper.valueToTree(input);

        // 등록 요청에서 전달되지 않은 필드는 제거한다.
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);

        return write(null, fields);
    }

    // 선박 등록 및 수정 요청에서 허용된 필드만 반영한다.
    @Transactional
    public JsonNode write(Long id, JsonNode input) {

        if (input == null
                || !input.isObject()
                || input.isEmpty()
                || input.properties().stream()
                .anyMatch(field -> !WRITABLE.contains(field.getKey()))) {

            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CATALOG_INPUT",
                    "등록·수정할 항목을 확인해 주세요."
            );
        }

        // 신규 등록 또는 기존 선박 행 잠금
        Vessel entity = id == null
                ? Vessel.createForAdmin()
                : repository.findByIdForUpdate(id)
                .orElseThrow(this::missing);

        if (input.has("vesselCode")) {
            entity.setVesselCode(
                    input.get("vesselCode").isNull()
                            ? null
                            : input.get("vesselCode").asString()
            );
        }

        if (input.has("name")) {
            entity.setName(
                    input.get("name").isNull()
                            ? null
                            : input.get("name").asString()
            );
        }

        if (input.has("registrationNumber")) {
            entity.setRegistrationNumber(
                    input.get("registrationNumber").isNull()
                            ? null
                            : input.get("registrationNumber").asString()
            );
        }

        if (input.has("vesselType")) {
            entity.setVesselType(
                    input.get("vesselType").isNull()
                            ? null
                            : input.get("vesselType").asString()
            );
        }

        if (input.has("operatorName")) {
            entity.setOperatorName(
                    input.get("operatorName").isNull()
                            ? null
                            : input.get("operatorName").asString()
            );
        }

        if (input.has("lengthMm")) {
            entity.setLengthMm(
                    input.get("lengthMm").isNull()
                            ? null
                            : input.get("lengthMm").asInt()
            );
        }

        if (input.has("widthMm")) {
            entity.setWidthMm(
                    input.get("widthMm").isNull()
                            ? null
                            : input.get("widthMm").asInt()
            );
        }

        if (input.has("grossTonnage")) {
            entity.setGrossTonnage(
                    input.get("grossTonnage").isNull()
                            ? null
                            : input.get("grossTonnage").decimalValue()
            );
        }

        if (input.has("maxPassengers")) {
            entity.setMaxPassengers(
                    input.get("maxPassengers").isNull()
                            ? null
                            : input.get("maxPassengers").asInt()
            );
        }

        if (input.has("maxVehicles")) {
            entity.setMaxVehicles(
                    input.get("maxVehicles").isNull()
                            ? null
                            : input.get("maxVehicles").asInt()
            );
        }

        if (input.has("maxVehicleWeightKg")) {
            entity.setMaxVehicleWeightKg(
                    input.get("maxVehicleWeightKg").isNull()
                            ? null
                            : input.get("maxVehicleWeightKg").decimalValue()
            );
        }

        if (input.has("maxTotalLoadKg")) {
            entity.setMaxTotalLoadKg(
                    input.get("maxTotalLoadKg").isNull()
                            ? null
                            : input.get("maxTotalLoadKg").decimalValue()
            );
        }

        if (input.has("description")) {
            entity.setDescription(
                    input.get("description").isNull()
                            ? null
                            : input.get("description").asString()
            );
        }

        if (input.has("imageUrl")) {
            entity.setImageUrl(
                    input.get("imageUrl").isNull()
                            ? null
                            : input.get("imageUrl").asString()
            );
        }

        if (input.has("status")) {
            entity.setStatus(
                    input.get("status").isNull()
                            ? null
                            : input.get("status").asString()
            );
        }

        if (input.has("onlineWeightRatio")) {
            entity.setOnlineWeightRatio(
                    input.get("onlineWeightRatio").isNull()
                            ? null
                            : input.get("onlineWeightRatio").decimalValue()
            );
        }

        // 장비 정보가 전달된 경우에만 반영한다.
        if (input.has("equipmentConfig")) {

            JsonNode equipmentConfig = input.get("equipmentConfig");

            validateEquipmentConfig(equipmentConfig);

            entity.setEquipmentConfig(
                    json.persist(equipmentConfig)
            );
        }

        return json.view(
                repository.saveAndFlush(entity)
        );
    }

    // 선박 장비 설정의 기본 JSON 구조를 검증한다.
    private void validateEquipmentConfig(JsonNode equipmentConfig) {

        if (equipmentConfig == null
                || equipmentConfig.isNull()
                || !equipmentConfig.isObject()) {

            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_EQUIPMENT_CONFIG",
                    "선박 장비 설정은 JSON 객체여야 합니다."
            );
        }

        if (!equipmentConfig.has("cameras")
                || !equipmentConfig.get("cameras").isArray()) {

            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CAMERA_CONFIG",
                    "카메라 설정은 배열이어야 합니다."
            );
        }
    }

    // 선박 정보가 존재하지 않는 경우
    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND,
                "RESOURCE_NOT_FOUND",
                "기준정보를 찾을 수 없습니다."
        );
    }
}