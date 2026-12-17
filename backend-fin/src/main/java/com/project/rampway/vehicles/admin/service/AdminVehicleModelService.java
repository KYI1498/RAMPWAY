package com.project.rampway.vehicles.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.vehicles.admin.dto.VehicleModelDto;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.util.Set;

// 차량 길이·폭·높이·중량을 표준 제원으로 관리해 예약·배치에서 같은 기준을 사용하게 한다.
@Service("adminVehicleModelService")
@Transactional(readOnly = true)
public class AdminVehicleModelService {
    private static final Set<String> WRITABLE =
            Set.of(
                    "manufacturer",
                    "modelName",
                    "modelYear",
                    "trimName",
                    "vehicleType",
                    "lengthMm",
                    "widthMm",
                    "heightMm",
                    "curbWeightKg",
                    "maxWeightKg",
                    "seatCount",
                    "source");
    private final VehicleModelRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminVehicleModelService(
            VehicleModelRepository repository,
            JpaJson json,
            tools.jackson.databind.ObjectMapper mapper) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 표준 차량 제원 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 표준 차량 제원 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 표준 차량 제원 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(VehicleModelDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 표준 차량 제원 생성·수정에서 허용 필드만 반영한다.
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
        VehicleModel entity =
                id == null
                        ? VehicleModel.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        if (input.has("manufacturer"))
            entity.setManufacturer(
                    input.get("manufacturer").isNull()
                            ? null
                            : input.get("manufacturer").asString());
        if (input.has("modelName"))
            entity.setModelName(
                    input.get("modelName").isNull() ? null : input.get("modelName").asString());
        if (input.has("modelYear"))
            entity.setModelYear(
                    input.get("modelYear").isNull() ? null : input.get("modelYear").asInt());
        if (input.has("trimName"))
            entity.setTrimName(
                    input.get("trimName").isNull() ? null : input.get("trimName").asString());
        if (input.has("vehicleType"))
            entity.setVehicleType(
                    input.get("vehicleType").isNull() ? null : input.get("vehicleType").asString());
        if (input.has("lengthMm"))
            entity.setLengthMm(
                    input.get("lengthMm").isNull() ? null : input.get("lengthMm").asInt());
        if (input.has("widthMm"))
            entity.setWidthMm(input.get("widthMm").isNull() ? null : input.get("widthMm").asInt());
        if (input.has("heightMm"))
            entity.setHeightMm(
                    input.get("heightMm").isNull() ? null : input.get("heightMm").asInt());
        if (input.has("curbWeightKg"))
            entity.setCurbWeightKg(
                    input.get("curbWeightKg").isNull()
                            ? null
                            : input.get("curbWeightKg").decimalValue());
        if (input.has("maxWeightKg"))
            entity.setMaxWeightKg(
                    input.get("maxWeightKg").isNull()
                            ? null
                            : input.get("maxWeightKg").decimalValue());
        if (input.has("seatCount"))
            entity.setSeatCount(
                    input.get("seatCount").isNull() ? null : input.get("seatCount").asInt());
        if (input.has("source"))
            entity.setSource(input.get("source").isNull() ? null : input.get("source").asString());
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
