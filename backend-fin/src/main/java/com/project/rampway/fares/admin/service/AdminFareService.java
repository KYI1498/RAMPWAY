package com.project.rampway.fares.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.fares.admin.dto.FareDto;
import com.project.rampway.fares.entity.Fare;
import com.project.rampway.fares.repository.FareRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.util.Set;

// 출발·도착 항구와 승객·차량 구분에 따른 운임을 등록·변경한다.
@Service("adminFareService")
@Transactional(readOnly = true)
public class AdminFareService {
    private static final Set<String> WRITABLE =
            Set.of("departurePortId", "arrivalPortId", "fareType", "category", "amount", "status");
    private final FareRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminFareService(
            FareRepository repository, JpaJson json, tools.jackson.databind.ObjectMapper mapper) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 운임 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 운임 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 운임 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(FareDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 운임 생성·수정에서 허용 필드만 반영한다.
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
        Fare entity =
                id == null
                        ? Fare.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        if (input.has("departurePortId"))
            entity.setDeparturePortId(
                    input.get("departurePortId").isNull()
                            ? null
                            : input.get("departurePortId").asLong());
        if (input.has("arrivalPortId"))
            entity.setArrivalPortId(
                    input.get("arrivalPortId").isNull()
                            ? null
                            : input.get("arrivalPortId").asLong());
        if (input.has("fareType"))
            entity.setFareType(
                    input.get("fareType").isNull() ? null : input.get("fareType").asString());
        if (input.has("category"))
            entity.setCategory(
                    input.get("category").isNull() ? null : input.get("category").asString());
        if (input.has("amount"))
            entity.setAmount(input.get("amount").isNull() ? null : input.get("amount").asLong());
        if (input.has("status"))
            entity.setStatus(input.get("status").isNull() ? null : input.get("status").asString());
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
