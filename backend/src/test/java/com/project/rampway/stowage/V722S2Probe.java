package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;
/** Diagnostic 3/4 pattern: static construction, access and protection are separate stages. */
public final class V722S2Probe {
 static void staticCheck(Fixture f,Schedule s) {
  for(int i=0;i<s.frames().size();i++){
   var frame=s.frames().get(i);final int stop=i;var expected=new TreeSet<Long>();for(var v:f.requests())if(v.board()<=stop&&stop<v.exit())expected.add(v.id());check(frame.ids().equals(expected),"MISSING_ID");
   for(var c:frame.cars()){ZoneReplay.parked(c,frame.grid());for(var d:frame.cars())if(c.v().id()!=d.v().id())check(ZoneReplay.gap(c,d)>=600,"PARK_CLEARANCE");}
   check(LoadingGroupPolicy.DEFAULT.allows(frame.cars().stream().map(Car::v).toList())&&frame.cars().stream().mapToDouble(c->c.v().kg()).sum()<=175277,"GROUP_OR_WEIGHT");
  }
 }
 public static void main(String[] args)throws Exception{
  var rows=new ArrayList<String>();rows.add("fixture,profile,variant,bow_centers,stern_centers,static_result,path_result,protected_result,reason,elapsed_ms");var archive=new V722Archive(Path.of(args[1]));int total=0,stat=0,path=0,protect=0;
  for(var input:V72Inputs.read(Path.of(args[0])))if(input.f().name().equals("S2")){
   var f=input.f();var baseline=ZonePlan.value(archive.load(f));var grid=new Grid(25100,ZonePlan.lanes("B",6600,25100,List.of(2490,2490,2490),List.of(-3090d,0d,3090d)),ZonePlan.lanes("S",25100,49600,List.of(1900,1900,1900,1900),List.of(-4850d,-2350d,2350d,4850d)));var generator=new AdaptiveZones(f,8,0);
   for(int i=0;i<16;i++){long start=System.nanoTime();String st="NOT_FOUND",pa="NOT_RUN",pr="NOT_RUN",reason="";
    try{var candidate=generator.probeStatic(grid,i);staticCheck(f,candidate);st="PASS";stat++;
     var access=FreeSpaceVoyage.replay(f,candidate,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);pa=access.status();
     if(pa.equals("VALID_PLAN")){FreeSpaceVoyage.verifyReplay(f,candidate,access);path++;boolean ok=ZonePlan.value(candidate).eligible(baseline,false);pr=ok?"PASS":"REJECT";if(ok)protect++;}
    }catch(IllegalArgumentException|IllegalStateException ex){reason=ex.getMessage();}
    rows.add(String.format(Locale.ROOT,"%s,%s,%d,\"[-3090,0,3090]\",\"[-4850,-2350,2350,4850]\",%s,%s,%s,\"%s\",%.3f",f.name(),f.profile(),i,st,pa,pr,String.valueOf(reason).replace("\"","'"),(System.nanoTime()-start)/1e6));total++;
   }
  }
  Files.write(Path.of(args[2]),rows);System.out.println("PASS S2 3/4 diagnostic trials="+total+" static="+stat+" path="+path+" protected="+protect);
 }
}
