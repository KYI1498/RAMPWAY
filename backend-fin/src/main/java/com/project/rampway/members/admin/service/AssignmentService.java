package com.project.rampway.members.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.dto.*;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.admin.entity.AssignmentType;
import com.project.rampway.members.entity.*;
import com.project.rampway.members.repository.*;
import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.*;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;

// 현장·선박 관리자의 담당 배정을 등록·종료하고 변경 전후 내용을 감사 이력으로 남긴다.
@Service
@Transactional(readOnly = true)
public class AssignmentService {
    private final MemberRepository members;
    private final VesselAssignmentRepository vessels;
    private final StopAssignmentRepository stops;
    private final AccessAuditRepository audits;
    private final VesselRepository ships;
    private final VoyageStopRepository voyageStops;
    private final VoyageRepository voyages;
    private final PortRepository ports;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public AssignmentService(
            MemberRepository members,
            VesselAssignmentRepository vessels,
            StopAssignmentRepository stops,
            AccessAuditRepository audits,
            VesselRepository ships,
            VoyageStopRepository voyageStops,
            VoyageRepository voyages,
            PortRepository ports,
            JpaJson json,
            ObjectMapper mapper) {
        this.members = members;
        this.vessels = vessels;
        this.stops = stops;
        this.audits = audits;
        this.ships = ships;
        this.voyageStops = voyageStops;
        this.voyages = voyages;
        this.ports = ports;
        this.json = json;
        this.mapper = mapper;
    }

    // 회원·배정 대상·운항·종료 여부로 선박 또는 기항지 담당 배정을 페이지 조회한다.
    public Page<AssignmentResponse> list(
            AssignmentType type,
            Long member,
            Long target,
            Long voyage,
            Boolean active,
            Pageable page) {
        if (type == AssignmentType.VESSEL) {
            Specification<VesselAssignment> filter =
                    (root, query, cb) ->
                            cb.and(
                                    member == null
                                            ? cb.conjunction()
                                            : cb.equal(root.get("memberId"), member),
                                    target == null
                                            ? cb.conjunction()
                                            : cb.equal(root.get("vesselId"), target),
                                    active == null
                                            ? cb.conjunction()
                                            : active
                                                    ? cb.isNull(root.get("endedAt"))
                                                    : cb.isNotNull(root.get("endedAt")));
            return vessels.findAll(filter, page).map(this::view);
        }
        List<Long> voyageStopIds =
                voyage == null
                        ? null
                        : voyageStops.findByVoyageId(voyage).stream().map(s -> s.getId()).toList();
        Specification<StopAssignment> filter =
                (root, query, cb) ->
                        cb.and(
                                member == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("memberId"), member),
                                target == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("voyageStopId"), target),
                                voyageStopIds == null
                                        ? cb.conjunction()
                                        : root.get("voyageStopId").in(voyageStopIds),
                                active == null
                                        ? cb.conjunction()
                                        : active
                                                ? cb.isNull(root.get("endedAt"))
                                                : cb.isNotNull(root.get("endedAt")));
        return stops.findAll(filter, page).map(this::view);
    }

    // 계정 역할·대상 존재 여부와 중복 활성 배정을 검사하여 담당 배정·감사 이력을 저장한다.
    @Transactional
    public AssignmentResponse assign(AssignmentType type, long actor, long member, long target) {
        var account = members.lockById(member).orElseThrow(this::missing);
        if (!"ACTIVE".equals(account.getStatus()) || account.getRole() != type.role.toMemberRole()) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT, "INVALID_ASSIGNEE", "활성 상태와 관리자 역할을 확인해 주세요.");
        }
        AssignmentResponse result;
        if (type == AssignmentType.VESSEL) {
            if (!ships.existsById(target)) throw missing();
            if (vessels.existsByMemberIdAndVesselIdAndEndedAtIsNull(member, target))
                throw duplicate();
            var assignment = new VesselAssignment();
            assignment.setMemberId(member);
            assignment.setVesselId(target);
            assignment.setAssignedBy(actor);
            result = view(vessels.saveAndFlush(assignment));
        } else {
            if (!voyageStops.existsById(target)) throw missing();
            if (stops.existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(member, target))
                throw duplicate();
            var assignment = new StopAssignment();
            assignment.setMemberId(member);
            assignment.setVoyageStopId(target);
            assignment.setAssignedBy(actor);
            result = view(stops.saveAndFlush(assignment));
        }
        audit(actor, member, type.assignedAction(), Map.of(), result);
        return result;
    }

    // 계정과 배정을 잠가 담당 배정을 종료한다.
    // 이미 종료한 배정에는 이력을 중복 생성하지 않는다.
    @Transactional
    public void end(AssignmentType type, long actor, long id) {
        if (type == AssignmentType.VESSEL) {
            var saved = vessels.findById(id).orElseThrow(this::missing);
            members.lockById(saved.getMemberId()).orElseThrow(this::missing);
            saved = vessels.findByIdForUpdate(id).orElseThrow(this::missing);
            if (saved.getEndedAt() == null) {
                saved.setEndedAt(Instant.now().truncatedTo(MICROS));
                audit(
                        actor,
                        saved.getMemberId(),
                        type.unassignedAction(),
                        Map.of("active", true),
                        Map.of("active", false));
            }
        } else {
            var saved = stops.findById(id).orElseThrow(this::missing);
            members.lockById(saved.getMemberId()).orElseThrow(this::missing);
            saved = stops.findByIdForUpdate(id).orElseThrow(this::missing);
            if (saved.getEndedAt() == null) {
                saved.setEndedAt(Instant.now().truncatedTo(MICROS));
                audit(
                        actor,
                        saved.getMemberId(),
                        type.unassignedAction(),
                        Map.of("active", true),
                        Map.of("active", false));
            }
        }
    }

    // 역할 변경·정지 전에 모든 활성 배정을 종료하고 FK 검사보다 먼저 DB에 반영한다.
    @Transactional
    public void endForMember(long actor, long member) {
        for (var assignment : vessels.findByMemberIdAndEndedAtIsNull(member))
            end(AssignmentType.VESSEL, actor, assignment.getId());
        for (var assignment : stops.findByMemberIdAndEndedAtIsNull(member))
            end(AssignmentType.STOP, actor, assignment.getId());
        // 배정 종료를 먼저 반영해 회원 역할 변경이 활성 배정의 외래키 제약에 걸리지 않게 한다.
        vessels.flush();
        stops.flush();
    }

    // 역할·상태·배정 변경의 관리자와 전후 값을 access_audits에 기록한다.
    @Transactional
    public void audit(long actor, long member, String action, Object before, Object after) {
        var audit = new AccessAudit();
        audit.setActorId(actor);
        audit.setTargetMemberId(member);
        audit.setAction(action);
        audit.setBeforeValue(json.persist(mapper.valueToTree(before)));
        audit.setAfterValue(json.persist(mapper.valueToTree(after)));
        audits.save(audit);
    }

    // 회원·작업 종류별 권한 변경 감사 이력을 페이지 조회한다.
    public Page<AccessAuditResponse> audits(Long member, String action, String keyword, Pageable page) {
        String term = keyword == null ? "" : keyword.strip().toLowerCase(java.util.Locale.ROOT);
        Specification<AccessAudit> filter =
                (root, query, cb) ->
                        cb.and(
                                member == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("targetMemberId"), member),
                                action == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("action"), action),
                                term.isBlank() ? cb.conjunction() : cb.or(
                                        cb.like(root.get("actorId").as(String.class), "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%", '!'),
                                        cb.like(root.get("targetMemberId").as(String.class), "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%", '!'),
                                        cb.like(cb.lower(root.get("action")), "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%", '!')));
        return audits.findAll(filter, page)
                .map(
                        a ->
                                new AccessAuditResponse(
                                        a.getId(),
                                        a.getActorId(),
                                        a.getTargetMemberId(),
                                        a.getAction(),
                                        json.view(a.getBeforeValue()),
                                        json.view(a.getAfterValue()),
                                        time(a.getCreatedAt())));
    }

    private AssignmentResponse view(VesselAssignment a) {
        return new AssignmentResponse(
                a.getId(),
                a.getMemberId(),
                a.getVesselId(),
                null,
                null,
                null,
                null,
                null,
                a.getAssignedBy(),
                time(a.getAssignedAt()),
                time(a.getEndedAt()));
    }

    private AssignmentResponse view(StopAssignment a) {
        var stop = voyageStops.findById(a.getVoyageStopId()).orElseThrow(this::missing);
        var voyage = voyages.findById(stop.getVoyageId()).orElseThrow(this::missing);
        var port = ports.findById(stop.getPortId()).orElseThrow(this::missing);
        return new AssignmentResponse(
                a.getId(),
                a.getMemberId(),
                null,
                stop.getId(),
                voyage.getId(),
                voyage.getVoyageNumber(),
                port.getName(),
                stop.getStopOrder(),
                a.getAssignedBy(),
                time(a.getAssignedAt()),
                time(a.getEndedAt()));
    }

    private OffsetDateTime time(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "ASSIGNMENT_NOT_FOUND", "배정 대상을 찾을 수 없습니다.");
    }

    private AdminRequestException duplicate() {
        return new AdminRequestException(
                HttpStatus.CONFLICT, "DUPLICATE_ASSIGNMENT", "이미 활성 배정이 있습니다.");
    }
}
