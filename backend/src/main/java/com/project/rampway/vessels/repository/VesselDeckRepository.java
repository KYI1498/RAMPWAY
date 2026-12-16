package com.project.rampway.vessels.repository;

import com.project.rampway.vessels.entity.VesselDeck;
import org.springframework.data.jpa.repository.JpaRepository;

// vessel_decks 영속 데이터에 접근한다.
public interface VesselDeckRepository extends JpaRepository<VesselDeck, Long> {
}
