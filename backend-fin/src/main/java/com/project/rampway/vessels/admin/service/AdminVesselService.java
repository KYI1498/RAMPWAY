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

import java.util.Set;

// 선박 제원과 적재 한도를 등록·변경하고 관리자 화면에 필요한 기준정보를 조회한다.
@Service("adminVesselService")
@Transactional(readOnly = true)
public class AdminVesselService {
    private static final Set<String> WRITABLE =
            Set.of(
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
                    "onlineWeightRatio");
    private final VesselRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminVesselService(
            VesselRepository repository, JpaJson json, tools.jackson.databind.ObjectMapper mapper) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 선박 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 선박 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 선박 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(VesselDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 선박 생성·수정에서 허용 필드만 반영한다.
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
        Vessel entity =
                id == null
                        ? Vessel.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        if (input.has("vesselCode"))
            entity.setVesselCode(
                    input.get("vesselCode").isNull() ? null : input.get("vesselCode").asString());
        if (input.has("name"))
            entity.setName(input.get("name").isNull() ? null : input.get("name").asString());
        if (input.has("registrationNumber"))
            entity.setRegistrationNumber(
                    input.get("registrationNumber").isNull()
                            ? null
                            : input.get("registrationNumber").asString());
        if (input.has("vesselType"))
            entity.setVesselType(
                    input.get("vesselType").isNull() ? null : input.get("vesselType").asString());
        if (input.has("operatorName"))
            entity.setOperatorName(
                    input.get("operatorName").isNull()
                            ? null
                            : input.get("operatorName").asString());
        if (input.has("lengthMm"))
            entity.setLengthMm(
                    input.get("lengthMm").isNull() ? null : input.get("lengthMm").asInt());
        if (input.has("widthMm"))
            entity.setWidthMm(input.get("widthMm").isNull() ? null : input.get("widthMm").asInt());
        if (input.has("grossTonnage"))
            entity.setGrossTonnage(
                    input.get("grossTonnage").isNull()
                            ? null
                            : input.get("grossTonnage").decimalValue());
        if (input.has("maxPassengers"))
            entity.setMaxPassengers(
                    input.get("maxPassengers").isNull()
                            ? null
                            : input.get("maxPassengers").asInt());
        if (input.has("maxVehicles"))
            entity.setMaxVehicles(
                    input.get("maxVehicles").isNull() ? null : input.get("maxVehicles").asInt());
        if (input.has("maxVehicleWeightKg"))
            entity.setMaxVehicleWeightKg(
                    input.get("maxVehicleWeightKg").isNull()
                            ? null
                            : input.get("maxVehicleWeightKg").decimalValue());
        if (input.has("maxTotalLoadKg"))
            entity.setMaxTotalLoadKg(
                    input.get("maxTotalLoadKg").isNull()
                            ? null
                            : input.get("maxTotalLoadKg").decimalValue());
        if (input.has("description"))
            entity.setDescription(
                    input.get("description").isNull() ? null : input.get("description").asString());
        if (input.has("imageUrl"))
            entity.setImageUrl(
                    input.get("imageUrl").isNull() ? null : input.get("imageUrl").asString());
        if (input.has("status"))
            entity.setStatus(input.get("status").isNull() ? null : input.get("status").asString());
        if (input.has("onlineWeightRatio"))
            entity.setOnlineWeightRatio(
                    input.get("onlineWeightRatio").isNull()
                            ? null
                            : input.get("onlineWeightRatio").decimalValue());
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
