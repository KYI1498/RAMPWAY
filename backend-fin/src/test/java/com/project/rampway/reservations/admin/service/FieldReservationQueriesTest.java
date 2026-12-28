package com.project.rampway.reservations.admin.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.entity.StopAssignment;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class FieldReservationQueriesTest {
    private final StopAssignmentRepository assignments = mock(StopAssignmentRepository.class);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final AdminReservationQueries queries = mock(AdminReservationQueries.class);
    private final FieldReservationQueries service = new FieldReservationQueries(assignments, reservations, queries);
    private final SessionPrincipal field = new SessionPrincipal(7L, 1L, Role.FIELD_MANAGER, null, null, null);

    @Test
    void listUsesOnlyActiveAssignedStops() {
        var assignment = new StopAssignment();
        assignment.setVoyageStopId(42L);
        when(assignments.findByMemberIdAndEndedAtIsNull(7L)).thenReturn(List.of(assignment));
        service.list(field, "", null, null, 0, 10);
        verify(queries).reservations("", null, null, null, null, 0, 10, Set.of(42L));
    }

    @Test
    void otherRolesCannotUseFieldApi() {
        var admin = new SessionPrincipal(7L, 1L, Role.ADMIN, null, null, null);
        assertThrows(ApiException.class, () -> service.list(admin, "", null, null, 0, 10));
        verifyNoInteractions(queries);
    }
}
