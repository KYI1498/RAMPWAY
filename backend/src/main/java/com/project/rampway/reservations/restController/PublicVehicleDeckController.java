package com.project.rampway.reservations.restController;

import com.project.rampway.reservations.service.ReservationGuidanceService;
import com.project.rampway.reservations.service.PublicVoyageDeckService;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 번호판으로 고객 정보 없이 차량의 확정 배치만 조회한다.
@RestController
@RequestMapping("/api/guidance")
public class PublicVehicleDeckController {
    private final ReservationGuidanceService guidance;
    private final PublicVoyageDeckService voyageDecks;

    public PublicVehicleDeckController(ReservationGuidanceService guidance, PublicVoyageDeckService voyageDecks) {
        this.guidance = guidance;
        this.voyageDecks = voyageDecks;
    }

    public record Lookup(String plateNumber) {}

    @org.springframework.web.bind.annotation.GetMapping("/voyages/{id}/vehicle-decks")
    public ResponseEntity<List<PublicVoyageDeckService.DeckView>> voyageDecks(
            @org.springframework.web.bind.annotation.PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(voyageDecks.forVoyage(id));
    }

    @PostMapping("/vehicle-deck")
    public ResponseEntity<List<ReservationGuidanceService.PublicDeck>> lookup(@RequestBody Lookup request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.publicDeck(request.plateNumber()));
    }
}
