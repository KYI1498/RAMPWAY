package com.project.rampway.voyages.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.voyages.admin.dto.VoyageDto;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.repository.VoyageRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.util.Set;

// 운항 일정과 선박을 등록·변경하며 수정 가능한 운항 상태인지 확인한다.
@Service("adminVoyageService")
@Transactional(readOnly = true)
public class AdminVoyageService {
    private static final Set<String> WRITABLE =
            Set.of(
                    "vesselId",
                    "voyageNumber",
                    "operationDate",
                    "scheduledDepartureAt",
                    "scheduledArrivalAt");
    private final VoyageRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminVoyageService(
            VoyageRepository repository, JpaJson json, tools.jackson.databind.ObjectMapper mapper) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
    }

    // 운항 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 운항 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 운항 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(VoyageDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 운항 생성·수정에서 허용 필드만 반영한다.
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
        Voyage entity =
                id == null
                        ? Voyage.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        if (id != null && !"SCHEDULED".equals(entity.getStatus())) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT, "VOYAGE_ALREADY_STARTED", "시작한 운항 일정은 변경할 수 없습니다.");
        }
        if (input.has("vesselId"))
            entity.setVesselId(
                    input.get("vesselId").isNull() ? null : input.get("vesselId").asLong());
        if (input.has("voyageNumber"))
            entity.setVoyageNumber(
                    input.get("voyageNumber").isNull()
                            ? null
                            : input.get("voyageNumber").asString());
        if (input.has("operationDate"))
            entity.setOperationDate(
                    input.get("operationDate").isNull()
                            ? null
                            : java.time.LocalDate.parse(input.get("operationDate").asString()));
        if (input.has("scheduledDepartureAt"))
            entity.setScheduledDepartureAt(
                    input.get("scheduledDepartureAt").isNull()
                            ? null
                            : java.time.Instant.parse(
                                    input.get("scheduledDepartureAt").asString()));
        if (input.has("scheduledArrivalAt"))
            entity.setScheduledArrivalAt(
                    input.get("scheduledArrivalAt").isNull()
                            ? null
                            : java.time.Instant.parse(input.get("scheduledArrivalAt").asString()));
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
