package com.project.rampway.placement.admin.service;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.entity.PlacementJob;
import com.project.rampway.placement.repository.PlacementJobRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SystemPlacementQueueTest {
    @Test
    void systemRequestCanBeClaimedWithoutMemberId() {
        var repository = mock(PlacementJobRepository.class);
        var json = mock(JpaJson.class);
        var job = PlacementJob.createForAdmin();
        job.setId(10L);
        job.setVoyageId(133L);
        job.setVoyageStopId(654L);
        job.setRequestedBy(null);
        job.setRequestSource("SYSTEM");
        job.setRequestKey("online-close:133:654");
        job.setExecutionMode("FINAL");
        job.setStatus("QUEUED");
        when(repository.findFirstByStatusOrderByRequestedAtAscIdAsc("QUEUED"))
                .thenReturn(Optional.of(job));
        when(json.view(job.getInputSnapshot())).thenReturn(mock(JsonNode.class));

        var claimed = new PlacementJobService(repository, json).claimNext().orElseThrow();

        assertNull(claimed.actor());
        assertEquals("SYSTEM", claimed.source());
        assertEquals("RUNNING", job.getStatus());
    }
}
