package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** V6.6 전체 조건을 이전 후보 재검증 후 동일 450회 예산으로 재실행한다. */
public final class V67Matrix {
    private static PrintWriter summary,legs,placements,lanes,clearance;
    private static int rows,validated,missing,seeded;
    private static String q(Object v){return "\""+String.valueOf(v).replace("\"","\"\"")+"\"";}
    private static String csv(Map<String,String> row,List<String> fields){return fields.stream().map(x->q(row.getOrDefault(x,""))).collect(Collectors.joining(","));}
    private static String ids(List<StowageEngine.Placement> ps){return ps.stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    private static String rejected(StowageEngine.Result r){return r.rejected().stream().map(x->x.id()+":"+x.reason()).collect(Collectors.joining("|"));}
    private static void measured(String caseId,long vehicleId,String relation,double actual,double required,String status,String note){
        clearance.printf(Locale.ROOT,"%s,%d,%s,%s,%s,%s,%s%n",q(caseId),vehicleId,relation,Double.isNaN(actual)?"N/A":String.format(Locale.ROOT,"%.6f",actual),Double.isNaN(required)?"N/A":String.format(Locale.ROOT,"%.3f",required),status,q(note));
        if(status.equals("PASS")&&actual+1e-7<required)throw new AssertionError("clearance audit "+caseId+" "+relation);
    }
    static void auditTo(PrintWriter writer, String key, CasingPlanner.LayoutPlan lp) {
        clearance = writer;
        audit(key, lp);
    }
    private static void audit(String key,CasingPlanner.LayoutPlan lp){
        var d=lp.plan().deck();var ps=lp.plan().result().placements();
        for(var p:ps){var v=p.vehicle();double left=p.x()-v.width()/2.0,right=p.x()+v.width()/2.0,front=p.z()-v.length()/2.0,rear=p.z()+v.length()/2.0;
            double wall=Math.min(Math.min(left+d.width()/2.0,d.width()/2.0-right),Math.min(front-d.maneuver(),d.length()-rear));
            measured(key,v.id(),"DECK_WALL",wall,d.wall(),"PASS","Minimum of lateral and longitudinal boundaries");
            double nearest=Double.POSITIVE_INFINITY;
            for(var other:ps)if(other.vehicle().id()!=v.id()){
                double dx=Math.abs(p.x()-other.x())-(v.width()+other.vehicle().width())/2.0;
                double dz=Math.abs(p.z()-other.z())-(v.length()+other.vehicle().length())/2.0;
                nearest=Math.min(nearest,Math.max(dx,dz));
            }
            measured(key,v.id(),"VEHICLE_GAP",Double.isInfinite(nearest)?Double.NaN:nearest,d.gap(),Double.isInfinite(nearest)?"N/A":"PASS","Minimum over pairs of max(axis separation)");
            if(lp.geometry().obstacles().isEmpty()){measured(key,v.id(),"CASING_SIDE",Double.NaN,600,"N/A","No obstacle");measured(key,v.id(),"STAIR_ENTRANCE",Double.NaN,1000,"N/A","No obstacle");continue;}
            for(var obstacle:lp.geometry().obstacles()){
                var physical=obstacle.physical();var zone=obstacle.noParking(d);
                boolean overlapZ=front<zone.maxZ()&&rear>zone.minZ();
                boolean overlapX=left<zone.maxX()&&right>zone.minX();
                double side=Double.NaN;
                if(overlapZ){side=right<=physical.minX()?physical.minX()-right:left>=physical.maxX()?left-physical.maxX():-1;}
                measured(key,v.id(),"CASING_SIDE",side,obstacle.clearance().sideMm(),Double.isNaN(side)?"N/A":"PASS",obstacle.id()+"; relevant only when Z overlaps exclusion");
                double entry=overlapX&&rear<=physical.minZ()?physical.minZ()-rear:Double.NaN;
                measured(key,v.id(),"STAIR_ENTRANCE",entry,obstacle.clearance().entranceMm(),Double.isNaN(entry)?"N/A":"PASS",obstacle.id()+"; -Z face, expanded X overlap");
                measured(key,v.id(),"CASING_REAR",Double.NaN,obstacle.clearance().rearMm(),"N/A","Rear is not reachable in straight-lane model");
                measured(key,v.id(),"BULKHEAD",Double.NaN,600,"N/A","No internal bulkhead in fixture");
            }
        }
    }
    private static void writeDetails(V67Archive.Key k,RecoveryPlanner.Stage s,List<StowageEngine.Vehicle> input){
        var lp=s.best();var plan=lp.plan();var d=plan.deck();var ps=plan.result().placements();
        String key=String.join("/",k.scenario(),k.profile(),k.cap(),k.layout(),k.wall(),k.phase(),k.strategy(),k.objective());
        audit(key,lp);
        var m=MassWeightedBalanceEvaluator.evaluate(plan,V63Tests.BUDGET,0);
        var previous=new TreeSet<Long>();
        for(var segment:m.segments()){
            var active=ps.stream().filter(p->p.vehicle().board()<=segment.stop()&&p.vehicle().exit()>segment.stop()).map(p->p.vehicle().id()).collect(Collectors.toCollection(TreeSet::new));
            var unloaded=new TreeSet<>(previous);unloaded.removeAll(active);var loaded=new TreeSet<>(active);loaded.removeAll(previous);
            legs.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%s,%d,%s,%d,%s,%s,%.3f,%.9f,%.9f,%.9f,%.9f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f,%.12f,%.12f,175277%n",
                    k.scenario(),k.profile(),k.cap(),k.layout(),k.wall(),k.phase(),k.strategy(),k.objective(),segment.stop(),q(active),active.size(),q(unloaded),q(loaded),segment.weightKg(),segment.gxMm(),segment.gzMm(),segment.gxMm(),segment.gzMm()-BalancePolicy.targetZ(d),segment.ex(),segment.ez(),segment.centerScore(),segment.mxKgM(),segment.mzKgM(),segment.weightedX(),segment.weightedZ(),segment.weightedScore());previous=active;
        }
        for(var p:ps){var v=p.vehicle();placements.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%s,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.9f,0,%.9f,0,false,%s,%s%n",k.scenario(),k.profile(),k.cap(),k.layout(),k.wall(),k.phase(),k.strategy(),k.objective(),v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder(),s.source());}
        for(int i=0;i<d.lanes();i++){double x=lp.geometry().laneCenters().get(i);lanes.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%s,%d,%.9f,%.1f,%.1f,%.1f,%s,%s%n",k.scenario(),k.profile(),k.cap(),k.layout(),k.wall(),k.phase(),k.strategy(),k.objective(),i,x,d.laneWidth(i),(double)d.maneuver()+d.wall(),lp.geometry().accessibleEnd(d,x,d.laneWidth(i)),q(lp.geometry().obstacles().stream().map(DeckObstacle::id).toList()),s.source());}
    }
    public static void main(String[] args)throws Exception{
        Path prior=Path.of(args[0]),out=Path.of(args[1]);Files.createDirectories(out);var archive=new V67Archive(prior);
        var oldLines=Files.readAllLines(prior.resolve("test-results.csv"));var header=V65Replay.parse(oldLines.getFirst());
        try(var a=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")));var b=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));var c=new PrintWriter(Files.newBufferedWriter(out.resolve("placement-results.csv")));var d=new PrintWriter(Files.newBufferedWriter(out.resolve("lane-results.csv")));var e=new PrintWriter(Files.newBufferedWriter(out.resolve("clearance-validation.csv")))){
            summary=a;legs=b;placements=c;lanes=d;clearance=e;
            summary.println(oldLines.getFirst()+",source_engine,budget,actual_candidates,valid_candidates,invalid_candidates,duplicate_candidates,seed_status,incumbent_source,setup_ms,validation_ms,previous_placed_count,previous_placed_ids,prior_fingerprint");
            legs.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,stop_order,active_ids,active_count,unloaded_ids,newly_loaded_ids,W_kg,Gx_mm,Gz_mm,Dx_mm,Dz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ewx,Ewz,Ew,reference_weight_kg");
            placements.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,y_mm,z_mm,rotation,fixed,loading_order,candidate_source");
            lanes.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,lane,x_mm,width_mm,conservative_z_min_mm,conservative_z_max_mm,obstacle_ids,candidate_source");
            clearance.println("case_key,vehicle_id,relation,actual_mm,required_mm,status,note");
            for(var entry:archive.rows().entrySet()){
                var k=entry.getKey();var old=entry.getValue();var input=archive.input(k);var seed=archive.seed(k,input);
                var base=V66Fixtures.deck(Integer.parseInt(k.wall()),Double.parseDouble(k.cap()));var obs=V66Fixtures.obstacles(base,V67Archive.length(k.layout()));
                var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET).begin(base,0,input,obs,PlacementStrategy.valueOf(k.strategy()),BalanceObjective.valueOf(k.objective()),k.phase().equals("FIXED_SET"),seed);
                var stage=session.advance(450);var result=new LinkedHashMap<>(old);int oldCount=Integer.parseInt(old.get("placed_count"));
                if(seed!=null){if(!stage.seedStatus().equals("ACCEPTED"))throw new AssertionError("valid prior seed rejected "+k);seeded++;}
                if(stage.best()==null){
                    for(String field:List.of("placed_ids","rejected_ids_and_reasons","loaded_kg","floor_area_ratio_gross","floor_area_ratio_net","voyage_max","voyage_mean","voyage_weighted_max","voyage_weighted_mean","max_abs_mx_kgm","max_abs_mz_kgm","worst_E_stop_order","worst_Ew_stop_order","max_abs_mx_stop_order","max_abs_mz_stop_order","lane_pattern"))result.put(field,"N/A");
                    result.put("placed_count","0");result.put("same_vehicle_set","N/A");result.put("validation","NOT_VALIDATED");missing++;
                }else{
                    var lp=stage.best();var plan=lp.plan();var m=MassWeightedBalanceEvaluator.evaluate(plan,V63Tests.BUDGET,0);
                    if(seed!=null&&plan.result().placements().size()<oldCount)throw new AssertionError("prior count lost "+k);
                    if(k.phase().equals("FIXED_SET")&&plan.result().placements().size()!=input.size())throw new AssertionError("fixed set lost "+k);
                    result.put("placed_count",Integer.toString(plan.result().placements().size()));result.put("placed_ids",ids(plan.result().placements()));result.put("rejected_ids_and_reasons",rejected(plan.result()));result.put("loaded_kg",Double.toString(plan.result().kg()));
                    double area=plan.result().placements().stream().mapToDouble(p->p.vehicle().length()*(double)p.vehicle().width()/1e6).sum();
                    result.put("floor_area_ratio_gross",Double.toString(area/Double.parseDouble(old.get("nominal_parking_area_m2"))));result.put("floor_area_ratio_net",Double.toString(area/Double.parseDouble(old.get("net_nominal_parking_area_m2"))));
                    result.put("voyage_max",Double.toString(m.centerMax()));result.put("voyage_mean",Double.toString(m.centerMean()));result.put("voyage_weighted_max",Double.toString(m.weightedMax()));result.put("voyage_weighted_mean",Double.toString(m.weightedMean()));
                    result.put("max_abs_mx_kgm",Double.toString(m.maxAbsMx()));result.put("max_abs_mz_kgm",Double.toString(m.maxAbsMz()));result.put("worst_E_stop_order",Integer.toString(m.worstCenterStop()));result.put("worst_Ew_stop_order",Integer.toString(m.worstWeightedStop()));result.put("max_abs_mx_stop_order",Integer.toString(m.maxAbsMxStop()));result.put("max_abs_mz_stop_order",Integer.toString(m.maxAbsMzStop()));result.put("lane_pattern",plan.deck().widths().toString());
                    result.put("same_vehicle_set",k.phase().equals("FIXED_SET")?"true":"N/A");result.put("validation","PASS");
                    new PlacementValidator().validate(plan,0,List.of(),input,lp.geometry());writeDetails(k,stage,input);validated++;
                }
                result.put("time_ms",Double.toString((stage.setupNanos()+stage.cumulativeNanos())/1e6));result.put("explored_candidates",Integer.toString(stage.evaluated()));result.put("limit_reached",Boolean.toString(stage.limitReached()));result.put("search_status",stage.status());result.put("path_validation","STRAIGHT_LANE_ONLY");result.put("source_version","V6.7");
                summary.println(csv(result,header)+",V67_RECOVERY,450,"+stage.evaluated()+","+stage.valid()+","+stage.invalid()+","+stage.duplicate()+","+stage.seedStatus()+","+stage.source()+","+(stage.setupNanos()/1e6)+","+(stage.validationNanos()/1e6)+","+oldCount+","+q(old.get("placed_ids"))+",V66_ARCHIVE");
                rows++;if(rows%44==0){System.out.println("PASS matrix rows="+rows);System.out.flush();}
            }
        }
        System.out.println("TOTAL matrix="+rows+" validated="+validated+" missing="+missing+" previous_valid_seed="+seeded);
    }
}
