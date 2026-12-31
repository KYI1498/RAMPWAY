package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.vessels.entity.VesselDeck;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.voyages.entity.Voyage;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 선박 번호와 무관하게 확정 예산을 사용하고 미설정 예산은 허용하지 않는지 확인한다.
class VesselLoadPolicyResolverTest {
    private final ObjectMapper json = new ObjectMapper();
    private final VesselDeckRepository decks = mock(VesselDeckRepository.class);
    private final VesselLoadPolicyResolver resolver = new VesselLoadPolicyResolver(decks);

    @Test
    void usesFrozenBudgetForAnyVessel() throws Exception {
        var voyage = voyage(99L, "{\"decks\":[{\"vehicleLimitKg\":1200},{\"vehicleLimitKg\":800}]}");
        assertEquals(new BigDecimal("2000"), resolver.combinedVehicleLimit(voyage));
        verifyNoInteractions(decks);
    }

    @Test
    void readsLegacyAreaSnapshotFromMatchingActiveDecks() throws Exception {
        var voyage = voyage(99L, "{\"decks\":[{\"usableVehicleAreaMm2\":1000}]}");
        when(decks.findByVesselId(99L)).thenReturn(List.of(deck(1000L, 900, 1000)));
        assertEquals(0, new BigDecimal("900").compareTo(resolver.combinedVehicleLimit(voyage)));
    }

    @Test
    void rejectsMissingOrChangedLegacyBudget() throws Exception {
        var voyage = voyage(99L, "{\"decks\":[{\"usableVehicleAreaMm2\":1000}]}");
        when(decks.findByVesselId(99L)).thenReturn(List.of(deck(2000L, 900, 1000)));
        assertThrows(ApiException.class, () -> resolver.combinedVehicleLimit(voyage));
        when(decks.findByVesselId(99L)).thenReturn(List.of(deck(1000L, 0, 1000)));
        assertThrows(ApiException.class, () -> resolver.combinedVehicleLimit(voyage));
    }

    private Voyage voyage(long vesselId, String snapshot) throws Exception {
        var voyage = new Voyage();
        voyage.setVesselId(vesselId);
        voyage.setVehicleSpacePolicySnapshot(json.readTree(snapshot));
        return voyage;
    }

    private VesselDeck deck(long area, long vehicleLimit, long deckLimit) throws Exception {
        var deck = new VesselDeck();
        deck.setStatus("ACTIVE");
        deck.setUsableVehicleAreaMm2(area);
        deck.setMaxWeightKg(BigDecimal.valueOf(deckLimit));
        deck.setLayoutData(json.readTree("{\"weight_budget\":{\"vehicle_limit_kg\":" + vehicleLimit + "}}"));
        return deck;
    }
}
