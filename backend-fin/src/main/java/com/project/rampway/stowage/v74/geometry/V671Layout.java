package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.*;

import java.util.List;

/** V6.7.1 가상 갑판 운영 기준. 높이 구역은 추가하지 않는다. */
public final class V671Layout {
    public static final int MIN_WALL_MM = 600;
    public static final int MIN_VEHICLE_GAP_MM = 600;
    public static final int CASING_LENGTH_MM = 7000;
    private V671Layout() { }

    public static void validateDeck(StowageEngine.Deck deck) {
        if (deck.wall() < MIN_WALL_MM || deck.gap() < MIN_VEHICLE_GAP_MM) {
            throw new IllegalArgumentException("Vehicle gap and deck wall gap must each be >= 600 mm");
        }
    }

    /** 실제 측량값이 아닌 고정 가상 갑판이며, 기본 케이싱은 defaultCasing을 사용한다. */
    public static StowageEngine.Deck deck(double maxKg, List<Integer> laneWidths) {
        return new StowageEngine.Deck(12175, 38670, 4500, 6000, 600, 600, maxKg, laneWidths);
    }

    public static List<DeckObstacle> defaultCasing(StowageEngine.Deck deck) {
        return casing(deck, CASING_LENGTH_MM);
    }

    /** 0은 OPEN, 5000은 비교 모델, 7000은 기본 모델이다. */
    public static List<DeckObstacle> casing(StowageEngine.Deck deck, int lengthMm) {
        validateDeck(deck);
        if (lengthMm == 0) return List.of();
        if (lengthMm != 5000 && lengthMm != CASING_LENGTH_MM)
            throw new IllegalArgumentException("Unsupported comparison casing length");
        double stern = deck.length() - 300.0; // 구조물의 위치이며 차량-외벽 간격이 아니다.
        return List.of(new DeckObstacle("CENTRAL_CASING", DeckObstacle.Type.CASING,
                new DeckObstacle.Rectangle(-800, 800, stern - lengthMm, stern),
                new DeckObstacle.Clearance(600, 600, 1000)));
    }
}
