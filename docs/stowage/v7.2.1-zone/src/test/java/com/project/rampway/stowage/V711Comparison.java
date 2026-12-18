package com.project.rampway.stowage;

import java.util.*;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import com.project.rampway.stowage.FutureSpaceBeam.Path;
import com.project.rampway.stowage.FutureSpaceBeam.Revision;
import com.project.rampway.stowage.StowageEngine.Vehicle;

/** Blind search takes ONLY a locked manifest. Warm comparisons re-use the
 * identical candidate pool and add a separately revalidated incumbent. */
final class V711Comparison {
    record Trial(String strategy,List<State> states,int hold,List<Long> rejected,int evaluations,
                 double searchMs,double validationMs,double seedMs,Metrics metrics,String source) {
        boolean success(){return hold<0;}
    }
    static double elapsed(long t){return (System.nanoTime()-t)/1e6;}
    static Path path(Fixture f,List<State> states) {
        return new Path(new Revision(f.fingerprint(),f.visits()),f.initial(),states);
    }
    static Trial search(Fixture f,Strategy strategy,List<Path> seeds,double seedMs) {
        boolean beam=strategy==null;
        var revision=new Revision(f.fingerprint(),f.visits());
        var steps=new ArrayList<State>();
        var arrival=f.initial();
        Path carry=null;
        int evaluations=0,hold=-1;
        double search=0,validation=0;
        var missed=new ArrayList<Long>();
        for(int i=0;i<f.visits().size();i++) {
            var stop=f.visits().get(i);
            var due=arrival.cars().stream().filter(p->p.vehicle().exit()==stop.order()).map(p->p.vehicle().id()).toList();
            var left=unload(arrival,i,due);
            String before=hash(left);
            long clock=System.nanoTime();
            Proposal p;
            if(beam) {
                var options=i==0?seeds:List.of(carry.tail(left));
                var choice=FutureSpaceBeam.search(left,revision,16,500,options,new FutureSpaceBeam.Audit(){});
                carry=choice.prediction();
                p=choice.proposal();
            } else p=plan(left,f.visits().subList(i,f.visits().size()),strategy);
            search+=elapsed(clock);
            clock=System.nanoTime();
            evaluations+=p.evaluated();
            check(before.equals(hash(left)),"PREDICTION_LEAK");
            if(!p.complete()) {
                var actual=confirm(p,List.of());
                check(!actual.ready() && actual.actual().ids().equals(left.ids()),"FALSE_RELEASE");
                FixedPlacementValidator.transition(left,actual.actual(),Set.of(),List.of());
                for(var r:p.rejected()) missed.add(r.id());
                hold=i;validation+=elapsed(clock);break;
            }
            var on=stop.requests().stream().map(Vehicle::id).toList();
            var d=confirm(p,on);
            check(d.ready() && d.actual().equals(p.candidate()),"COMMIT");
            arrival=d.actual();steps.add(arrival);
            revision=revision.tail();validation+=elapsed(clock);
        }
        long clock=System.nanoTime();
        var metrics=hold<0?replay(f,capture(f,steps)):null;
        validation+=elapsed(clock);
        return new Trial(beam?"BEAM_FULL_VOYAGE":strategy.name(),List.copyOf(steps),hold,List.copyOf(missed),
            evaluations,search,validation,seedMs,metrics,"SEARCH");
    }
    static Trial warm(Fixture f,Proof witness,Trial blind) {
        long tic=System.nanoTime();
        var m=replay(f,witness);
        var states=witness.visits().stream().map(Visit::departure).toList();
        double ms=elapsed(tic);
        Trial choice=blind;
        if(blind.strategy.equals("BEAM_FULL_VOYAGE")) {
            var inputs=new ArrayList<Path>();
            inputs.add(path(f,states));
            if(blind.success()) inputs.add(path(f,blind.states));
            choice=search(f,null,inputs,blind.seedMs+blind.searchMs+blind.validationMs);
        }
        boolean keep=!choice.success() || m.peakEw()<choice.metrics.peakEw() ||
             m.peakEw()==choice.metrics.peakEw() && m.meanEw()<=choice.metrics.meanEw();
        return new Trial(blind.strategy,keep?states:choice.states,-1,List.of(),choice.evaluations,choice.searchMs,
             choice.validationMs+ms,choice.seedMs,keep?m:choice.metrics,keep?"WITNESS":"SEARCH");
    }
    static List<Trial> compare(Fixture f,Proof witness) {
        var trials=new ArrayList<Trial>();
        for(var strategy:Strategy.values()) trials.add(search(f,strategy,List.of(),0));
        var full=trials.getLast();
        trials.add(search(f,null,full.success()?List.of(path(f,full.states)):List.of(),full.searchMs+full.validationMs));
        for(int i=0;i<4;i++) trials.add(warm(f,witness,trials.get(i)));
        return List.copyOf(trials);
    }
}
