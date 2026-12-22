package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.*;

import java.util.Objects;

/** 축에 평행한 가상 구조물. 계단 입구는 -Z 면에 있다고 가정한다. */
public record DeckObstacle(String id, Type type, Rectangle physical, Clearance clearance) {
    public enum Type { CASING, BULKHEAD, FIRE_EQUIPMENT, DESIGNATED_ROUTE }
    public record Clearance(double sideMm, double rearMm, double entranceMm) {
        public Clearance {
            if (!Double.isFinite(sideMm) || !Double.isFinite(rearMm) || !Double.isFinite(entranceMm)
                    || sideMm < 0 || rearMm < 0 || entranceMm < 0) {
                throw new IllegalArgumentException("Invalid clearance");
            }
        }
    }
    public record Rectangle(double minX, double maxX, double minZ, double maxZ) {
        public Rectangle {
            if (!Double.isFinite(minX) || !Double.isFinite(maxX) || !Double.isFinite(minZ)
                    || !Double.isFinite(maxZ) || minX >= maxX || minZ >= maxZ) {
                throw new IllegalArgumentException("Invalid rectangle");
            }
        }
        public double areaSquareMetres() { return (maxX - minX) * (maxZ - minZ) / 1_000_000.0; }
    }
    public DeckObstacle {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Missing obstacle ID");
        Objects.requireNonNull(type);
        Objects.requireNonNull(physical);
        Objects.requireNonNull(clearance);
        if (type == Type.CASING && (clearance.sideMm() < 600 || clearance.rearMm() < 600
                || clearance.entranceMm() < 1000)) {
            throw new IllegalArgumentException("CASING requires side/rear >= 600 mm and entrance >= 1000 mm");
        }
        if (type == Type.BULKHEAD && (clearance.sideMm() < 600 || clearance.rearMm() < 600
                || clearance.entranceMm() < 600)) {
            throw new IllegalArgumentException("BULKHEAD requires clearance >= 600 mm");
        }
        if ((type == Type.FIRE_EQUIPMENT || type == Type.DESIGNATED_ROUTE)
                && (clearance.sideMm() < 1000 || clearance.rearMm() < 1000 || clearance.entranceMm() < 1000)) {
            throw new IllegalArgumentException("Fire equipment and designated routes require clearance >= 1000 mm");
        }
    }
    /** 확장 후 갑판 적재 구역으로 절단한다. 경계 접촉은 허용한다. */
    public Rectangle noParking(StowageEngine.Deck deck) {
        return new Rectangle(
                Math.max(-deck.width() / 2.0, physical.minX() - clearance.sideMm()),
                Math.min(deck.width() / 2.0, physical.maxX() + clearance.sideMm()),
                Math.max(deck.maneuver(), physical.minZ() - clearance.entranceMm()),
                Math.min(deck.length(), physical.maxZ() + clearance.rearMm()));
    }
}
