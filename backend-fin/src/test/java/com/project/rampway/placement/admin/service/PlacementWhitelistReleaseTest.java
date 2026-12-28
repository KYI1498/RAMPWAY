package com.project.rampway.placement.admin.service;

import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.entity.VoyageSegment;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlacementWhitelistReleaseTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final MemberRepository members = mock(MemberRepository.class);
    private final PlacementPlanService plans = mock(PlacementPlanService.class);
    private final PlacementJobService jobs = mock(PlacementJobService.class);
    private final PlacementInputService inputs = mock(PlacementInputService.class);
    private final VoyageSegment segment = new VoyageSegment();
    private PlacementService service;

    @BeforeEach
    void setUp() {
        var member = mock(Member.class);
        when(member.getStatus()).thenReturn("ACTIVE");
        when(member.getRole()).thenReturn(AdminRole.VESSEL_MANAGER.toMemberRole());
        when(members.findById(3L)).thenReturn(Optional.of(member));
        when(members.lockById(3L)).thenReturn(Optional.of(member));
        var scope = Optional.of(new PlacementInputService.StopScope(7, 17, 27, 2, true));
        when(inputs.findAssignedStop(3L, 7L, false)).thenReturn(scope);
        when(inputs.findAssignedStop(3L, 7L, true)).thenReturn(scope);
        when(inputs.findVessel(27L)).thenReturn(json.createObjectNode());
        doAnswer(call -> {
            tools.jackson.databind.node.ObjectNode snapshot = call.getArgument(0);
            snapshot.putArray("segmentRevisions").addObject().put("segmentId", 31).put("revision", 2);
            return null;
        }).when(inputs).attachSegmentRevisions(any(), eq(17L));
        when(inputs.lockCurrentStopSegment(17L, 2)).thenReturn(Optional.of(segment));
        when(jobs.statusForUpdate(9L)).thenReturn("RUNNING");
        when(plans.insertPlan(anyLong(), anyLong(), anyLong(), any(), any(), any(),
                anyString(), any(), anyLong())).thenReturn(11L);
        when(plans.insertPlacement(anyLong(), anyLong(), anyLong(), anyInt(), anyLong(), anyLong(),
                any(), any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(1);
        service = new PlacementService(json, members, plans, mock(UnplacedVehicleService.class),
                jobs, inputs, mock(com.project.rampway.reservations.service.ReservationSpacePolicy.class), mock(PlacementEngineClient.class),
                mock(com.project.rampway.voyages.service.OperationalVoyageGuard.class), mock(Validator.class),
                mock(PlatformTransactionManager.class), false);
    }

    private tools.jackson.databind.JsonNode candidates() {
        var candidates = json.createArrayNode();
        var placement = candidates.addObject().putArray("placements").addObject();
        placement.put("reservationVehicleId", 41);
        placement.put("deckId", 51);
        placement.put("xMm", 100);
        placement.put("yMm", 200);
        placement.put("rotationDeg", 0);
        placement.put("isFixed", false);
        placement.put("loadingOrder", 1);
        placement.put("unloadingOrder", 1);
        return candidates;
    }

    private tools.jackson.databind.JsonNode inputFor(PlacementService.Mode mode) {
        var input = (tools.jackson.databind.node.ObjectNode) service.input(3, 7);
        if (mode == PlacementService.Mode.FINAL) input.putObject("retainedPositions");
        return input.put("executionMode", mode.name());
    }

    @Test
    void successfulFinalSaveReleasesOnlyCurrentDepartureSegment() {
        var input = inputFor(PlacementService.Mode.FINAL);
        service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9, input, candidates());
        assertNotNull(segment.getWhitelistReleasedAt());
        assertEquals("WHITELIST", segment.getProtectionReleaseDetails().get(0).path("pool").asText());
        assertEquals(3, segment.getProtectionReleaseDetails().get(0).path("releasedBy").asLong());
        verify(inputs).lockCurrentStopSegment(17L, 2);
        verify(inputs, times(1)).lockCurrentStopSegment(anyLong(), anyInt());
        verify(jobs).markSucceeded(9L);
    }

    @Test
    void finalPlanStoresCurrentSegmentRevisions() {
        service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9,
                inputFor(PlacementService.Mode.FINAL), candidates());
        var captured = org.mockito.ArgumentCaptor.forClass(tools.jackson.databind.JsonNode.class);
        verify(plans).insertPlan(eq(7L), eq(17L), eq(27L), isNull(), eq(9L), eq(1),
                eq("FINAL"), captured.capture(), eq(3L));
        var revision = captured.getValue().path("segmentRevisions").get(0);
        assertEquals(31, revision.path("segmentId").asLong());
        assertEquals(2, revision.path("revision").asLong());
    }

    @Test
    void changedInputAndFailedSaveDoNotRelease() {
        var input = inputFor(PlacementService.Mode.FINAL);
        var changed = input.deepCopy();
        ((tools.jackson.databind.node.ObjectNode) changed).put("changed", true);
        assertThrows(RuntimeException.class,
                () -> service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9, changed, candidates()));
        assertNull(segment.getWhitelistReleasedAt());
        when(plans.insertPlacement(anyLong(), anyLong(), anyLong(), anyInt(), anyLong(), anyLong(),
                any(), any(), any(), any(), anyBoolean(), anyBoolean())).thenReturn(0);
        assertThrows(RuntimeException.class,
                () -> service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9, input, candidates()));
        assertNull(segment.getWhitelistReleasedAt());
        verify(jobs, never()).markSucceeded(9L);
    }

    @Test
    void virtualCancelledEmptyAndReadOnlyPathsDoNotRelease() {
        var input = inputFor(PlacementService.Mode.FINAL);
        service.finishQueued(3, 7, PlacementService.Mode.VIRTUAL, 9,
                inputFor(PlacementService.Mode.VIRTUAL), candidates());
        assertNull(segment.getWhitelistReleasedAt());
        var empty = json.createArrayNode();
        empty.addObject().putArray("placements");
        service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9, input, empty);
        assertNull(segment.getWhitelistReleasedAt());
        when(jobs.statusForUpdate(9L)).thenReturn("CANCELLED");
        service.finishQueued(3, 7, PlacementService.Mode.FINAL, 9, input, candidates());
        assertNull(segment.getWhitelistReleasedAt());
    }

    @Test
    void repeatedReleaseKeepsOriginalAudit() {
        var original = Instant.parse("2026-01-01T00:00:00Z");
        segment.recordWhitelistRelease(original, 3, "first");
        segment.recordWhitelistRelease(original.plusSeconds(1), 4, "second");
        assertEquals(original, segment.getWhitelistReleasedAt());
        assertEquals(1, segment.getProtectionReleaseDetails().size());
    }
}

