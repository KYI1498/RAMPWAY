package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage;

import com.project.rampway.stowage.v74.space.FreeSpaceAccess;
import com.project.rampway.stowage.v74.space.ZonePlan;

import java.util.*;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;

/** Root-only planner with certified V7.2.1 fallback and explicit balance protection. */
public final class FreeSpacePlanner {
    public enum Protection { FREE_EW, LATERAL_PROTECTED, STRICT_PER_LEG }
    public record Settings(int beamWidth,int partialBudget,int eventBudget,int nodeBudget,int edgeBudget,int maxCandidatesPerVehicle) {
        public Settings {if(beamWidth<1||partialBudget<1||eventBudget<1||nodeBudget<2||edgeBudget<1||maxCandidatesPerVehicle<1)throw new IllegalArgumentException("INVALID_BUDGET");}
        public static Settings defaults(){return new Settings(8,2500,500,1500,30000,16);}
    }
    public record Decision(Schedule schedule,FreeSpaceVoyage.Replay proof,Value value,String source,
                           FreeSpaceVoyage.Replay sameOrder,FreeSpaceVoyage.Replay searchedOrder,
                           PartialPlacementSearch.Result partial,long elapsedNanos) { }
    private FreeSpacePlanner() { }
    /** May alter only uncommitted candidates; execution has a separate confirmed-event ledger. */
    public static Decision optimize(Fixture fixture,Schedule incumbent,Evidence incumbentProof,Protection protection,Settings settings) {
        Objects.requireNonNull(fixture);Objects.requireNonNull(incumbent);Objects.requireNonNull(incumbentProof);Objects.requireNonNull(protection);Objects.requireNonNull(settings);
        if(!fixture.initial().cars().isEmpty())throw new IllegalArgumentException("ROOT_ONLY_UNCOMMITTED_PLAN");
        long start=System.nanoTime();var gate=FreeSpaceAccess.Gate.defaultGate();
        var fallback=FreeSpaceVoyage.importLegacy(fixture,incumbent,incumbentProof,gate);
        if(!fallback.status().equals("VALID_PLAN"))throw new IllegalArgumentException("INCUMBENT_ACCESS_UNVERIFIED:"+fallback.status());
        FreeSpaceVoyage.verifyReplay(fixture,incumbent,fallback);
        var p1=FreeSpaceVoyage.replay(fixture,incumbent,gate,false,settings.eventBudget(),settings.nodeBudget(),settings.edgeBudget());
        var p2=FreeSpaceVoyage.replay(fixture,incumbent,gate,true,settings.eventBudget(),settings.nodeBudget(),settings.edgeBudget());
        if(p1.status().equals("VALID_PLAN"))FreeSpaceVoyage.verifyReplay(fixture,incumbent,p1);
        if(p2.status().equals("VALID_PLAN"))FreeSpaceVoyage.verifyReplay(fixture,incumbent,p2);
        var baseline=ZonePlan.value(incumbent);var grids=incumbent.frames().stream().map(Frame::grid).toList();
        var order=ZonePlan.bookings(incumbent).stream().map(Car::v).toList();
        var choices=PartialPlacementSearch.candidates(incumbent,new int[]{0,-600,600,-1200,1200},settings.maxCandidatesPerVehicle());
        var p3=PartialPlacementSearch.searchAcross(fixture,grids,order,choices,settings.beamWidth(),settings.partialBudget(),settings.eventBudget(),settings.nodeBudget(),settings.edgeBudget());
        var selected=incumbent;var proof=p2.status().equals("VALID_PLAN")?p2:fallback;var value=baseline;String source=p2.status().equals("VALID_PLAN")?"P2_SAME_LAYOUT":"V721_PROOF_REVERIFIED";
        if(p3.schedule()!=null && p3.replay()!=null && p3.replay().status().equals("VALID_PLAN")) {
            var candidate=ZonePlan.value(p3.schedule());boolean eligible=switch(protection){case FREE_EW->true;case LATERAL_PROTECTED->candidate.eligible(baseline,false);case STRICT_PER_LEG->candidate.eligible(baseline,true);};
            if(eligible && candidate.score().compare(baseline.score())<0){selected=p3.schedule();proof=p3.replay();value=candidate;source="P3_"+protection;}
        }
        FreeSpaceVoyage.verifyReplay(fixture,selected,proof);
        return new Decision(selected,proof,value,source,p1,p2,p3,System.nanoTime()-start);
    }
}
