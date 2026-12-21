package com.project.rampway.placement.admin.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.placement.admin.service.PlacementInputService;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class PlacementInputServiceWhitelistReleaseTest {
    @Test
    void releaseSetsOnlyMissingCurrentSegmentTimestamp() {
        var segment = new VoyageSegment();
        var segments = mock(VoyageSegmentRepository.class);
        when(segments.lockCurrentStopSegment(17L, 2)).thenReturn(Optional.of(segment));
        var service = service(segments);

        service.releaseCurrentStopWhitelist(17L, 2, 3L, "test plan created");

        assertNotNull(segment.getWhitelistReleasedAt());
        assertEquals(0, segment.getWhitelistReleasedAt().getNano() % 1_000);
        assertEquals("WHITELIST", segment.getProtectionReleaseDetails().get(0).path("pool").asText());
        assertEquals(3L, segment.getProtectionReleaseDetails().get(0).path("releasedBy").asLong());
        assertEquals(segment.getWhitelistReleasedAt().toString(),
                segment.getProtectionReleaseDetails().get(0).path("releasedAt").asText());
    }

    @Test
    void repeatedReleasePreservesOriginalTimestamp() {
        var original = Instant.parse("2026-01-02T03:04:05Z");
        var segment = new VoyageSegment();
        segment.setWhitelistReleasedAt(original);
        var details = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        details.addObject().put("pool", "WHITELIST").put("releasedBy", 3).put("reason", "existing");
        segment.setProtectionReleaseDetails(details);
        var segments = mock(VoyageSegmentRepository.class);
        when(segments.lockCurrentStopSegment(17L, 2)).thenReturn(Optional.of(segment));
        var service = service(segments);

        service.releaseCurrentStopWhitelist(17L, 2, 3L, "test plan created");

        assertSame(original, segment.getWhitelistReleasedAt());
        assertEquals(1, segment.getProtectionReleaseDetails().size());
    }

    private PlacementInputService service(VoyageSegmentRepository segments) {
        return new PlacementInputService(
                mock(VoyageStopRepository.class),
                segments,
                mock(VoyageRepository.class),
                mock(VesselRepository.class),
                mock(VesselDeckRepository.class),
                mock(VesselAssignmentRepository.class),
                mock(ReservationRepository.class),
                mock(ReservationVehicleRepository.class),
                mock(com.project.rampway.common.json.JpaJson.class),
                new ObjectMapper());
    }
}
