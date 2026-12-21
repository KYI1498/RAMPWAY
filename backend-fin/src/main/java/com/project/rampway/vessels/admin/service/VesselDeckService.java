package com.project.rampway.vessels.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.vessels.entity.VesselDeck;
import com.project.rampway.vessels.repository.*;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

// 선박 담당 범위를 확인해 갑판 구조를 조회·저장하고 다른 선박의 갑판 변경을 막는다.
@Service
@Transactional(readOnly = true)
public class VesselDeckService {
    private final VesselRepository vessels;
    private final VesselDeckRepository decks;
    private final AdminScopeService scopes;
    private final JpaJson json;

    public VesselDeckService(
            VesselRepository vessels,
            VesselDeckRepository decks,
            AdminScopeService scopes,
            JpaJson json) {
        this.vessels = vessels;
        this.decks = decks;
        this.scopes = scopes;
        this.json = json;
    }

    // 선박 갑판 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(long actor, long vessel, int page, int size) {
        scopes.requireVessel(actor, vessel, true);
        return AdminPage.from(
                decks.findByVesselId(vessel, PageRequest.of(page, size)).map(json::view));
    }

    // 선박 갑판 기준정보 상세를 조회한다.
    public JsonNode detail(long actor, long vessel, long id) {
        scopes.requireVessel(actor, vessel, true);
        return json.view(
                decks.findById(id)
                        .filter(d -> d.getVesselId() == vessel)
                        .orElseThrow(this::missing));
    }

    // 선박 갑판 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @Transactional
    public JsonNode write(long vessel, Long id, JsonNode input) {
        vessels.findByIdForUpdate(vessel).orElseThrow(this::missing);
        var deck =
                id == null
                        ? VesselDeck.createForAdmin()
                        : decks.findByIdForUpdate(id)
                                .filter(d -> d.getVesselId() == vessel)
                                .orElseThrow(this::missing);
        deck.setVesselId(vessel);
        if (input.has("deckName")) deck.setDeckName(input.get("deckName").asString());
        if (input.has("deckLevel")) deck.setDeckLevel(input.get("deckLevel").asInt());
        if (input.has("lengthMm")) deck.setLengthMm(input.get("lengthMm").asInt());
        if (input.has("widthMm")) deck.setWidthMm(input.get("widthMm").asInt());
        if (input.has("heightMm")) deck.setHeightMm(input.get("heightMm").asInt());
        if (input.has("maxWeightKg")) deck.setMaxWeightKg(input.get("maxWeightKg").decimalValue());
        if (input.has("layoutData")) deck.setLayoutData(json.persist(input.get("layoutData")));
        if (input.has("usableVehicleAreaMm2")) {
            if (!input.get("usableVehicleAreaMm2").isIntegralNumber()
                    || input.get("usableVehicleAreaMm2").longValue() <= 0) {
                throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_DECK_AREA",
                        "usableVehicleAreaMm2 must be a positive integer.");
            }
            deck.setUsableVehicleAreaMm2(input.get("usableVehicleAreaMm2").longValue());
        }
        if (input.has("protectedVehicleZones")) {
            if (!input.get("protectedVehicleZones").isObject()) {
                throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_PROTECTED_ZONES",
                        "protectedVehicleZones must be a JSON object.");
            }
            deck.setProtectedVehicleZones(json.persist(input.get("protectedVehicleZones")));
        }
        if (input.has("status")) deck.setStatus(input.get("status").asString());
        return json.view(decks.saveAndFlush(deck));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "DECK_NOT_FOUND", "선박 또는 갑판을 찾을 수 없습니다.");
    }
}
