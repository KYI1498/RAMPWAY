package com.project.rampway.stowage;
import java.util.List;

/** 공개된 가상 선박과 구조물 fixture. 실제 선박 도면이 아니다. */
public final class V66Fixtures {
    private V66Fixtures() {}
    static StowageEngine.Deck deck(int wall,double ratio) {
        return new StowageEngine.Deck(12175,38670,4500,6000,600,wall,V63Tests.BUDGET*ratio,List.of(1835,1835,1835));
    }
    static List<DeckObstacle> obstacles(StowageEngine.Deck deck,int length) {
        if(length==0)return List.of();
        double sternEnd=deck.length()-300;
        return List.of(new DeckObstacle("CENTRAL_CASING",DeckObstacle.Type.CASING,
                new DeckObstacle.Rectangle(-800,800,sternEnd-length,sternEnd),
                new DeckObstacle.Clearance(600,600,1000)));
    }
}
