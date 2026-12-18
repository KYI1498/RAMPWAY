package com.project.rampway.stowage;

import java.util.*;
import java.nio.file.Files;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;

/** Deterministic proposed reservations. No retries by deleting requests. */
final class V711Fixtures {
    static final int[] SEEDS={71101,71102,91704};
    static final int LIMIT=30000;
    final int kind,seed,profile;
    final Random random;
    final List<Vehicle> cars=new ArrayList<>();
    final List<State> built=new ArrayList<>();
    final String name,method;
    int attempts;
    V711Fixtures(int kind,int seed,int profile) {
        this.kind=kind;this.seed=seed;this.profile=profile;
        name=kind==0?"S2":kind<0?"S1":String.format(Locale.ROOT,"NORMAL_%02d",kind);
        method=kind<=0?"ORIGINAL":kind<=3 || kind==9?"CONSTRUCTIVE":"DEMAND";
        random=new Random(seed+kind*331L);
    }
    Vehicle add(int type,int board,int exit) {
        var v=V63Tests.vehicle(cars.size()+1,type,profile,board,exit);
        cars.add(v);return v;
    }
    Fixture draft(java.nio.file.Path baseline)throws Exception {
        if(kind<=0) {
            for(var line:Files.readAllLines(baseline.resolve("scenario-requests.csv"))) {
                if(!line.startsWith(name+","+V63Tests.profile(profile)+",")) continue;
                var a=line.replace("\"","").split(",");
                var v=add(VehicleType.valueOf(a[3]).ordinal(),Integer.parseInt(a[8]),Integer.parseInt(a[9]));
                check(v.id()==Long.parseLong(a[2]) && v.kg()==Double.parseDouble(a[7]) && v.length()==Integer.parseInt(a[4])
                    && v.width()==Integer.parseInt(a[5]) && v.height()==Integer.parseInt(a[6]),"ORIGINAL");
            }
            check(cars.size()==(kind==0?33:49),"ORIGINAL_COUNT");
        } else if(method.equals("CONSTRUCTIVE")) construct();
        else demand();
        return new Fixture(name,seed,kind<=0?"V7-original":"V711-r1",V63Tests.profile(profile),V7Tests.route(cars),State.empty());
    }
    static Layout layout(List<Integer> widths) {
        var d=V681Layout.deck(1,widths);
        var x=new ArrayList<Double>();
        for(int i=0;i<widths.size();i++) x.add(d.x(i));
        return new Layout(widths,x);
    }
    private void place(List<Placement> ps,Layout l,int lane,int type,int board,int exit) {
        var car=add(type,board,exit);
        var slot=FutureSpaceBeam.slot(new State(l,ps),car,lane);
        check(slot.fits(),"CONSTRUCTION_SLOT");
        ps.add(new Placement(car,lane,slot.x(),slot.end()-car.length()/2d,ps.size()+1));
        attempts++;
    }
    private void construct() {
        var l=layout(Collections.nCopies(kind==9?3:kind==1?4:5,kind==9?2500:1835));
        var ps=new ArrayList<Placement>();
        for(int stop=0;stop<5;stop++) {
            final int visit=stop;
            var released=ps.stream().filter(p->p.vehicle().exit()==visit).toList();
            ps.removeAll(released);
            if(kind==9) {
                int side=seed%2==0?2:0;
                if(stop==0) {
                    place(ps,l,side,3,0,1);place(ps,l,side,1,0,1);
                    place(ps,l,2-side,3,0,4);
                    for(int j=0;j<2+seed%3;j++) place(ps,l,1,random.nextInt(2),0,3);
                } else if(stop==1) place(ps,l,side,3,1,3);
                else if(stop==3) place(ps,l,side,4,3,4);
            } else if(stop==0) {
                for(int lane=0;lane<l.widths().size();lane++) {
                    int n=kind==1?4:kind==2?5:lane==2?6:8;
                    var exits=new ArrayList<Integer>(List.of(4,3,2,1));
                    while(exits.size()<n) exits.add(1+random.nextInt(4));
                    exits.sort(Comparator.reverseOrder());
                    for(int exit:exits) place(ps,l,lane,kind==3?1:random.nextInt(5)==0?0:1,0,exit);
                }
            } else if(stop<4) {
                for(var p:released) place(ps,l,p.lane(),p.vehicle().type().ordinal(),stop,stop+1);
            }
            built.add(new State(l,ps));
        }
        // Extract the immutable demand from the completed voyage.
        var source=new TreeMap<Long,Vehicle>();
        for(var s:built) for(var p:s.cars()) source.put(p.vehicle().id(),p.vehicle());
        check(cars.equals(List.copyOf(source.values())),"EXTRACT");
        cars.clear();cars.addAll(source.values());
    }
    private void demand() {
        int variable=seed%3;
        if(kind==8) {
            add(8,0,4);add(8,0,3);
            for(int i=0;i<4;i++) add(3,0,i<2?3:2);
            add(variable,0,1);add(3,1,3);add(3,1,2);
            add(4,2,4);add(3,3,4);
            return;
        }
        add(0,0,4);add(1,0,4);
        if(kind==4){add(3,0,3);add(4,0,2);add(3,1,2);add(4,2,3);}
        if(kind==5){add(7,0,4);add(8,0,2);add(7,2,4);}
        if(kind==6){add(9,2,4);add(9,2,4);}
        if(kind==7) add(13,3,4);
        if(kind==10){add(3,0,2);add(4,1,2);add(9,2,3);add(13,3,4);}
        for(int i=0;i<9+variable;i++) add(random.nextInt(3),0,1+i%3);
        add(0,1,2);add(1,1,3);add(0,2,3);add(1,3,4);
    }
    private List<Stop> route;
    List<State> oracle(Fixture f) {
        if(!built.isEmpty()) return List.copyOf(built);
        route=f.visits();
        if(kind==0) {
            State s=f.initial();
            for(int i=0;i<route.size();i++) {
                var a=plan(FutureSpaceBeam.discharged(s,route.get(i)),route.subList(i,route.size()),Strategy.FULL_VOYAGE);
                attempts+=a.evaluated();
                if(!a.complete()) return List.of();
                built.add(s=a.candidate());
            }
            return List.copyOf(built);
        }
        // Fixed-width straight lanes. Each branch only appends a new vehicle.
        for(var widths:List.of(List.of(2500,2500,2500,2300),List.of(2500,1900,1900,2500),List.of(2500,2500,2500))) {
            var start=new State(layout(widths),List.of());
            if(visit(0,start)) return List.copyOf(built);
            if(attempts>=LIMIT) break;
        }
        return List.of();
    }
    private boolean visit(int i,State previous) {
        if(i==route.size()) return true;
        var stop=route.get(i);
        var next=FutureSpaceBeam.discharged(previous,stop);
        var batch=stop.requests().stream().sorted(Comparator.comparingInt(Vehicle::exit).reversed()
            .thenComparing(Comparator.comparingInt(Vehicle::width).reversed())
            .thenComparing(Comparator.comparingInt(Vehicle::length).reversed())).toList();
        return insert(i,next,batch,0);
    }
    private boolean insert(int i,State s,List<Vehicle> batch,int at) {
        if(at==batch.size()) {
            FixedPlacementValidator.validate(s,i);
            built.add(s);
            if(visit(i+1,s)) return true;
            built.removeLast();return false;
        }
        if(attempts>=LIMIT) return false;
        attempts++;
        var v=batch.get(at);
        var options=new ArrayList<FutureSpaceBeam.Slot>();
        for(int j=0;j<s.layout().widths().size();j++) {
            var q=FutureSpaceBeam.slot(s,v,j);
            if(q.fits()) options.add(q);
        }
        // Prefer the narrowest legal lane, packing destinations together.
        options.sort(Comparator.comparingInt(FutureSpaceBeam.Slot::width)
            .thenComparingDouble(FutureSpaceBeam.Slot::end));
        for(var q:options) {
            var ps=new ArrayList<>(s.cars());
            ps.add(new Placement(v,q.lane(),q.x(),q.end()-v.length()/2d,at+1));
            if(insert(i,new State(s.layout(),ps),batch,at+1)) return true;
        }
        return false;
    }
}

