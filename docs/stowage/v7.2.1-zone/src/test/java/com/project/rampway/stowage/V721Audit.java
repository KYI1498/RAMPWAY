package com.project.rampway.stowage;

import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import static com.project.rampway.stowage.MultiStopPlanner.State;

/** Additional evidence for section failures and resume semantics. No candidate is supplied to the benchmark. */
public final class V721Audit {
    public static void main(String[] args)throws Exception {
        var folder=Path.of(args[1]);
        try(var w=new PrintWriter(Files.newBufferedWriter(folder.resolve("section-slot-audit.csv")))) {
            w.println("fixture,profile,variant,board,id,length,width,height,exit,segment,center,segmentWidth,lowCenter,highCenter,blockers,reasons,scope");
            try(var details=new PrintWriter(Files.newBufferedWriter(folder.resolve("section-tall-proposals.csv")))) {
            details.println("fixture,profile,variant,id,type,board,exit,x,z,zMax,stage");
            for(var input:V72Inputs.read(Path.of(args[0]))) if(input.split().equals("ORIGINAL")) {
                var f=input.f();var engine=new AdaptiveZones(f,8,0);var grid=engine.sectionExample();
                for(int trial=0;trial<16;trial++) {
                    try {engine.probe(grid,trial);}
                    catch(IllegalArgumentException|IllegalStateException e) {
                        for(var p:engine.partial())if(p.v().height()>3000)details.println(f.name()+","+f.profile()+","+trial+","+p.v().id()+","+p.v().type()+","+p.v().board()+","+p.v().exit()+","+p.x()+","+p.z()+","+p.hi()+",UNCOMMITTED");
                        var v=engine.failure();if(v==null)continue;
                        for(var l:grid.all()) {
                            double lo=l.start()+v.length()/2d,hi=Math.min(l.limit(v.width()),v.height()>3000?25100:49600)-v.length()/2d;
                            var reason=new TreeSet<String>();var blockers=new TreeSet<Long>();
                            if(l.width()<v.width())reason.add("WIDTH");
                            for(var a:engine.partial()) {
                                var q=a.v();
                                if(v.board()>=q.exit() || q.board()>=v.exit() || Math.abs(l.x()-a.x())>=(v.width()+q.width())/2d+600 ||
                                    a.hi()+600<=l.start() || l.end()+600<=a.lo())continue;
                                boolean front=v.board()>q.board() || v.exit()<q.exit();
                                boolean back=v.board()<q.board() || v.exit()>q.exit();
                                if(front && back)reason.add("ORDER_CONFLICT");
                                if(back)lo=Math.max(lo,a.hi()+600+v.length()/2d);
                                else hi=Math.min(hi,a.lo()-600-v.length()/2d);
                                blockers.add(q.id());
                            }
                            if(lo>hi)reason.add("NO_INTERVAL");
                            check(!reason.isEmpty(),"SLOT_DIAGNOSTIC");
                            w.println(f.name()+","+f.profile()+","+trial+","+v.board()+","+v.id()+","+v.length()+","+v.width()+","+
                                v.height()+","+v.exit()+","+l.id()+","+l.x()+","+l.width()+","+lo+","+hi+",\""+blockers+"\",\""+reason+
                                "\",LOCAL_GREEDY_NO_EDGE_REACHED");
                        }
                    }
                }
            }
        }
        }
        var g=V721Boundary.make(0,0);
        var v=V721Boundary.v(1,1500,0,4);
        var f=new Fixture("RESUME",721,"test","LEGACY",V7Tests.route(List.of(v)),State.empty());
        var old=assemble(f,g,List.of(car(g,v,0,16600,0)));
        var changed=AdaptiveZones.emptySuffix(f,old,1,new Grid(g.cut(),g.bow(),lanes("S",25100,49600,
            List.of(1800,1900),List.of(-2200d,2200d))));
        var history=route(f,old);var exec=new ZoneReplay.Execution(f,old,history);
        exec.confirm(history.moves().getFirst());
        var proof=route(f,changed);var resumed=exec.resume(f,0,old,changed,proof);
        check(resumed.actual().equals(exec.actual()),"RESUME");
        resumed.confirm(proof.moves().getLast());
        check(resumed.complete(),"RESUME_COMPLETE");
        System.out.println("PASS committed prefix and occupied lane preserved after empty stern refit");
    }
}
