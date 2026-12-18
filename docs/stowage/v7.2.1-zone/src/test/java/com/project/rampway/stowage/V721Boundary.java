package com.project.rampway.stowage;

import java.util.*;
import java.io.PrintWriter;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.MultiStopPlanner.State;

final class V721Boundary {
    static int count;
    static PrintWriter out;
    static void ok(boolean yes,String name) {
        if(!yes)throw new AssertionError(name);
        count++;out.println(name+",PASS");System.out.println("PASS "+name);
    }
    static void fail(Runnable fn,String name) {
        try{fn.run();}catch(IllegalStateException|IllegalArgumentException e){ok(true,name+" "+e.getMessage());return;}
        throw new AssertionError(name);
    }
    static Vehicle v(long id,int h,int b,int e){return new Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,4000,1800,h,1300,b,e);}
    static Grid make(double bx,double sx) {
        return new Grid(25100,lanes("B",6600,25100,List.of(2000),List.of(bx)),
            lanes("S",25100,49600,List.of(1900),List.of(sx)));
    }
    static void run(PrintWriter w) {
        out=w;out.println("assertion,result");
        var grid=new Grid(25100,lanes("B",6600,25100,List.of(2490,2490,2490),List.of(-3090d,0d,3090d)),
            lanes("S",25100,49600,Collections.nCopies(4,1900),List.of(-4850d,-2350d,2350d,4850d)));
        ok(grid.bow().size()==3 && grid.stern().size()==4 && grid.stern().getFirst().limit(1900)==49600,"independent widths 4400 exact");
        fail(()->new Grid(25100,grid.bow(),lanes("S",25100,49600,List.of(1900,1900),List.of(2350d,4849d))),"4399 insufficient");
        var aligned=make(0,0);
        var a=v(1,1500,0,1);var b=v(2,1500,0,3);
        var bridge=car(aligned,a,0,25100,0);
        ZoneReplay.parked(bridge,aligned);
        ok(bridge.occupied().size()==2,"single pose crossing");
        fail(()->car(make(0,500),a,0,25100,0),"incompatible bridge");
        for(int h:new int[]{2999,3000,3001}) for(int end:new int[]{25100,25101}) {
            var t=car(aligned,v(10,h,0,3),0,end-2000,0);
            if(h==3001 && end==25101) fail(()->ZoneReplay.parked(t,aligned),"height 1mm intrusion");
            else {ZoneReplay.parked(t,aligned);ok(true,"height "+h+" end "+end);}
        }
        var front=car(aligned,b,0,23100,0);
        var aft=car(aligned,a,0,27700,1);
        var shortGap=car(aligned,a,0,27699,1);
        ok(ZoneReplay.gap(front,aft)==600 && ZoneReplay.gap(front,shortGap)==599,"gap 600 vs 599 across IDs");
        ok(connect(aligned,aft,List.of(front,aft),1,0,false)==null,"blocked early unload different IDs");
        ok(connect(aligned,aft,List.of(front),0,0,true)==null,"blocked entry");
        var across=make(-3200,3200);
        var staggered=car(across,a,3200,36000,0);
        var m=connect(across,staggered,List.of(),0,0,true);
        ZoneReplay.sweep(m,across,List.of());
        ok(m.path().size()>=3,"continuous geometric corridor");
        var mid=car(across,b,-3200,13900,0);
        fail(()->ZoneReplay.sweep(m,across,List.of(mid)),"swept blocker between endpoints");
        fail(()->ZoneReplay.sweep(new Move(0,0,true,staggered,m.edge(),List.of(new Point(-3200,-2000),
            new Point(-3200,20000),new Point(3200,20001),new Point(3200,36000)),9999),across,List.of()),"insufficient connector length");
        fail(()->ZoneReplay.sweep(new Move(0,0,true,staggered,m.edge(),List.of(),0),across,List.of()),"unverified path");
        var narrow=new Grid(25100,lanes("B",6600,25100,List.of(1799),List.of(0d)),aligned.stern());
        ok(connect(narrow,aft,List.of(),0,0,true)==null,"entry width");
        var alternate=new Grid(25100,lanes("B",6600,25100,List.of(1900,1900),List.of(-3200d,3200d)),across.stern());
        var move=connect(alternate,staggered,List.of(mid),0,0,true);
        ZoneReplay.sweep(move,alternate,List.of(mid));
        ok(move.path().size()==2,"same index different independent corridor");
        var trailer=V63Tests.vehicle(3,13,1,1,4);
        var residual=car(grid,b,-3090,18000,0);
        var early=car(grid,a,0,17500,1);
        var late=car(grid,trailer,0,16750,1);
        var f=new Fixture("EVENTS",1,"test","PDF_REFERENCE",V7Tests.route(List.of(a,b,trailer)),State.empty());
        var plan=assemble(f,grid,List.of(early,residual,late));
        var proof=route(f,plan);var session=new ZoneReplay.Execution(f,plan,proof);
        session.confirm(proof.moves().getFirst());
        fail(()->session.finish(0),"partial boarding HOLD");
        ok(session.actual().size()==1,"partial retained");
        session.confirm(proof.moves().get(1));
        fail(()->session.finish(1),"delayed discharge HOLD");
        fail(()->session.confirm(proof.moves().get(3)),"no trailer before discharge");
        ok(session.actual().size()==2 && session.actual().containsKey(1L),"pending car retained");
        session.confirm(proof.moves().get(2));session.confirm(proof.moves().get(3));
        ok(session.actual().containsKey(3L) && session.actual().get(2L).equals(residual),"same stop central trailer reuse");
        var resized=new Grid(25100,grid.bow(),lanes("S",25100,49600,List.of(2000),List.of(100d)));
        var changed=AdaptiveZones.emptySuffix(f,plan,1,resized);
        ok(changed.frames().getFirst().equals(plan.frames().getFirst()),"vacant band changed only after visit");
        fail(()->AdaptiveZones.emptySuffix(f,plan,1,new Grid(25100,lanes("B",6600,25100,List.of(2300,2490,2490),
            List.of(-3090d,0d,3090d)),grid.stern())),"occupied width change");
        var wrong=new ArrayList<>(proof.moves());wrong.removeFirst();
        fail(()->ZoneReplay.replay(f,plan,new Evidence(wrong,proof.fixed())),"missing event");
        var exact=car(aligned,a,0,27500,0);
        var outside=car(aligned,b,0,23000,0);
        ok(ZoneReplay.gap(exact,outside)<600,"static cross segment collision");
        var shifted=new ArrayList<>(plan.frames());
        shifted.set(1,new Frame(grid,List.of(late,car(grid,b,-3090,17999,0))));
        fail(()->ZoneReplay.replay(f,new Schedule(shifted),proof),"residual 1mm change");
    }
}
