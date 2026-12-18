package com.project.rampway.placement.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.placement.gateway.PlacementEngine;
import com.project.rampway.placement.repository.PlacementInputRepository;
import com.project.rampway.placement.repository.PlacementJobRepository;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.UnplacedVehicleRepository;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class PlacementServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final PlacementInputRepository inputs = testDouble(PlacementInputRepository.class);
    private final PlacementPlanRepository plans = testDouble(PlacementPlanRepository.class);
    private final PlacementJobRepository jobs = testDouble(PlacementJobRepository.class);
    private final PlacementEngine engine = testDouble(PlacementEngine.class);
    private final PlatformTransactionManager transactions = testDouble(PlatformTransactionManager.class);
    private final AtomicBoolean transactionOpen = new AtomicBoolean();
    private PlacementService service;

    @BeforeEach
    void configureAssignedVessel() {
        var members = testDouble(RampwayMemberRepository.class);
        var manager = new RampwayMember("manager", "선박 관리자", "fixture", "manager@example.test", "010");
        manager.changeRole(MemberRole.VESSEL_MANAGER);
        when(members.findByIdForUpdate(1L)).thenReturn(Optional.of(manager));
        when(inputs.findAssignedStop(1L, 10L, true))
                .thenReturn(Optional.of(new PlacementInputRepository.StopScope(10L, 20L, 30L, 1, true)));
        when(inputs.findVessel(30L)).thenReturn(json.readTree("{\"id\":30}"));
        when(transactions.getTransaction(any())).thenAnswer(invocation -> {
            transactionOpen.set(true);
            return new SimpleTransactionStatus();
        });
        doAnswer(invocation -> {
            transactionOpen.set(false);
            return null;
        }).when(transactions).commit(any());
        doAnswer(invocation -> {
            transactionOpen.set(false);
            return null;
        }).when(transactions).rollback(any());
        service = new PlacementService(json, members, plans, testDouble(UnplacedVehicleRepository.class),
                jobs, inputs, engine, testDouble(Validator.class), transactions, true);
    }

    @Test
    void dropsRecommendationWhenDeckChangesDuringEngineCall() {
        when(inputs.findActiveDecks(30L))
                .thenReturn(List.of(json.readTree("{\"id\":2,\"width_mm\":2000}")))
                .thenReturn(List.of(json.readTree("{\"id\":2,\"width_mm\":1900}")));
        when(engine.request(eq("recommend"), any())).thenAnswer(invocation -> {
            assertFalse(transactionOpen.get());
            return json.readTree("{\"candidates\":[{\"placements\":[]}]}");
        });
        var error = assertThrows(AdminRequestException.class,
                () -> service.recommend(1L, 10L, PlacementService.Mode.FINAL));
        assertEquals("PLACEMENT_INPUT_CHANGED", error.code());
        verifyNoInteractions(jobs);
    }

    @Test
    void rejectsApprovalWhenRevisionChangesDuringValidation() {
        var old = new PlacementPlanRepository.PlanRow(40L, 10L, 1, "DRAFT", "FINAL");
        var revised = new PlacementPlanRepository.PlanRow(40L, 10L, 2, "DRAFT", "FINAL");
        when(plans.findPlan(40L)).thenReturn(Optional.of(old)).thenReturn(Optional.of(old))
                .thenReturn(Optional.of(revised));
        when(plans.findDetailRow(40L)).thenReturn(json.readTree("{\"id\":40}"));
        when(engine.request(eq("validate"), any())).thenAnswer(invocation -> {
            assertFalse(transactionOpen.get());
            return json.readTree("{\"valid\":true}");
        });
        assertThrows(AdminRequestException.class, () -> service.decide(1L, 40L, new PlacementService.Decision(1, null), true));
        verify(plans, never()).supersedeApproved(10L);
        verify(plans, never()).approve(40L, 1L);
    }

    @Test
    void rejectsVirtualApprovalBeforeCallingEngine() {
        when(plans.findPlan(40L)).thenReturn(Optional.of(new PlacementPlanRepository.PlanRow(40L, 10L, 1, "DRAFT", "VIRTUAL")));
        var error = assertThrows(AdminRequestException.class,
                () -> service.decide(1L, 40L, new PlacementService.Decision(1, null), true));
        assertEquals("VIRTUAL_PLACEMENT", error.code());
        verifyNoInteractions(engine);
    }

    private static <T> T testDouble(Class<T> type) {
        return mock(type, withSettings().mockMaker(MockMakers.SUBCLASS));
    }
}
