package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** 재현 가능한 입력과 동일한 탐색 상한으로 구조물 및 외벽 설정을 비교한다. */
public final class V66Experiments {
    private static final int CANDIDATES=450;
    private static final double REF=175277;
    private static PrintWriter summary, legs, placements, lanes;
    private static int rows, validated, failures, limited;
    private static final Map<String,CasingPlanner.LayoutPlan> OPEN_FIXED=new LinkedHashMap<>();
    private static final int[][] DEMANDS={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},
            {4,4,2,0,0,0,0,0,1},{4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},
            {1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
    private static String q(Object x){return "\""+String.valueOf(x).replace("\"","\"\"")+"\"";}
    private static String id(List<StowageEngine.Placement> ps){return ps.stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    private static String reject(StowageEngine.Result r){return r.rejected().stream().map(x->x.id()+":"+x.reason()).collect(Collectors.joining("|"));}
    private static String layout(int length){return length==0?"OPEN":"CASING_L"+length;}
    private static List<StowageEngine.Vehicle> input(String name,int profile){
        if(name.equals("MIXED15"))return V63Tests.mixed(profile);
        if(name.startsWith("DEMAND_"))return V63Tests.repeat(DEMANDS[Integer.parseInt(name.substring(7))],profile,false);
        String[] parts=name.split("_");int type=switch(parts[1]){case "SMALL"->0;case "MEDIUM"->1;case "LARGE"->2;default->throw new IllegalArgumentException(name);};
        int[] counts=new int[15];counts[type]=Integer.parseInt(parts[2]);return V63Tests.repeat(counts,profile,true);
    }
    private static void record(String scenario,int profile,double cap,int wall,int length,String phase,
                               PlacementStrategy strategy,List<StowageEngine.Vehicle> vehicles,CasingPlanner.Outcome out) {
        String layout=layout(length), profileName=V63Tests.profile(profile), objective="CENTER_OFFSET";
        var base=V66Fixtures.deck(wall,cap);var fixture=V66Fixtures.obstacles(base,length);
        var geom=DeckGeometry.centered(base,fixture);double nominal=base.width()*(base.length()-base.maneuver())/1e6;
        double obstruction=geom.noParkingUnionArea(base),net=nominal-obstruction;
        String same=phase.equals("FIXED_SET")?"true":"N/A";
        if(out.result()==null){
            summary.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,DIR_600_600_1000,%s,%s,%s,%s,%d,0,\"\",%s,0,%.5f,%.5f,%.5f,N/A,N/A,N/A,N/A,N/A,N/A,N/A,N/A,N/A,N/A,\"\",%.3f,%d,%s,%s,NOT_VALIDATED,%s,V6.6%n",
                    scenario,profileName,cap,layout,wall,phase,strategy,objective,"N/A",vehicles.size(),q("SEARCH_NOT_FOUND"),nominal,obstruction,net,out.elapsedNanos()/1e6,out.exploredCandidates(),out.limitReached(),out.status(),out.pathValidation());
            rows++; failures++; summary.flush();return;
        }
        var lp=out.result();var plan=lp.plan();var deck=plan.deck();var geometry=lp.geometry();
        new PlacementValidator().validate(plan,0,List.of(),vehicles,geometry);validated++;
        var metrics=MassWeightedBalanceEvaluator.evaluate(plan,REF,0);var ps=plan.result().placements();
        double floor=ps.stream().mapToDouble(p->p.vehicle().length()*(double)p.vehicle().width()/1e6).sum();
        if(phase.equals("FIXED_SET")&&ps.size()!=vehicles.size())throw new AssertionError("Fixed set lost vehicles");
        summary.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,DIR_600_600_1000,%s,%s,%s,%s,%d,%d,%s,%s,%.3f,%.5f,%.5f,%.5f,%.9f,%.9f,%.9f,%.9f,%.9f,%.9f,%.3f,%.3f,%d,%d,%s,%.3f,%d,%s,%s,PASS,%s,V6.6%n",
                scenario,profileName,cap,layout,wall,phase,strategy,objective,same,vehicles.size(),ps.size(),q(id(ps)),q(reject(plan.result())),plan.result().kg(),nominal,obstruction,net,floor/nominal,floor/net,
                metrics.centerMax(),metrics.centerMean(),metrics.weightedMax(),metrics.weightedMean(),metrics.maxAbsMx(),metrics.maxAbsMz(),metrics.worstCenterStop(),metrics.worstWeightedStop(),q(deck.widths()),out.elapsedNanos()/1e6,out.exploredCandidates(),out.limitReached(),out.status(),out.pathValidation());
        var previous=new TreeSet<Long>();
        for(var segment:metrics.segments()){
            var active=ps.stream().filter(p->p.vehicle().exit()>segment.stop()).map(p->p.vehicle().id()).collect(Collectors.toCollection(TreeSet::new));
            var unloaded=new TreeSet<>(previous);unloaded.removeAll(active);var loaded=new TreeSet<>(active);loaded.removeAll(previous);
            legs.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,DIR_600_600_1000,%s,%s,%s,%d,N/A,%s,%d,%s,%s,%.3f,%.9f,%.9f,%.9f,%.9f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f,%.12f,%.12f,%.0f%n",
                    scenario,profileName,cap,layout,wall,phase,strategy,objective,segment.stop(),q(active),active.size(),q(unloaded),q(loaded),segment.weightKg(),segment.gxMm(),segment.gzMm(),segment.gxMm(),segment.gzMm()-BalancePolicy.targetZ(deck),segment.ex(),segment.ez(),segment.centerScore(),segment.mxKgM(),segment.mzKgM(),segment.weightedX(),segment.weightedZ(),segment.weightedScore(),REF);
            previous=active;
        }
        for(var p:ps){var v=p.vehicle();placements.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,%s,%s,%s,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.9f,0,%.9f,0,false,%s%n",
                scenario,profileName,cap,layout,wall,phase,strategy,objective,v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder());}
        for(int lane=0;lane<deck.lanes();lane++){
            double x=geometry.laneCenters().get(lane),end=geometry.accessibleEnd(deck,x,deck.laneWidth(lane));final int i=lane;
            int used=ps.stream().filter(p->p.lane()==i).mapToInt(p->p.vehicle().width()).max().orElse(0);
            lanes.printf(Locale.ROOT,"%s,%s,%.2f,%s,%d,%s,%s,%s,%d,%.9f,%.1f,%.1f,%.1f,%s,%.1f,%s%n",
                    scenario,profileName,cap,layout,wall,phase,strategy,objective,lane,x,deck.laneWidth(lane),(double)deck.maneuver()+deck.wall(),end,q(geometry.obstacles().stream().map(DeckObstacle::id).toList()),deck.laneWidth(lane)-used,out.pathValidation());
        }
        rows++;if(out.limitReached())limited++;summary.flush();legs.flush();placements.flush();lanes.flush();
    }
    private static void admission(String name,int profile,double cap,int wall,int length,PlacementStrategy strategy) {
        var input=input(name,profile);var deck=V66Fixtures.deck(wall,cap);
        var planner=new CasingPlanner(LoadingGroupPolicy.DEFAULT,CANDIDATES,REF);
        var out=planner.initial(deck,0,input,V66Fixtures.obstacles(deck,length),strategy,BalanceObjective.CENTER_OFFSET,false,null);
        if (length==0 && wall==300 && name.startsWith("CAP_")) {
            int expected=name.contains("SMALL")?35:name.contains("MEDIUM")?30:20;
            if (out.result()==null || out.result().plan().result().placements().size()!=expected)
                throw new AssertionError("OPEN capacity regression "+name+" "+strategy);
        }
        record(name,profile,cap,wall,length,"ADMISSION",strategy,input,out);
        if(profile==1&&cap==1&&length==0&&strategy==PlacementStrategy.AUTO
                &&List.of("MIXED15","DEMAND_1","DEMAND_2","DEMAND_3").contains(name))
            OPEN_FIXED.put(name+"/"+wall,out.result());
    }
    private static void fixed(String name,int wall,int length) {
        var source=OPEN_FIXED.get(name+"/"+wall);if(source==null)throw new IllegalStateException("Missing open baseline");
        var accepted=source.plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
        var inputPlan=source.plan().result();var cleaned=new DynamicPlanner.Plan(source.plan().deck(),new StowageEngine.Result(inputPlan.placements(),List.of(),inputPlan.kg(),inputPlan.momentKgM()));
        var openIncumbent=new CasingPlanner.LayoutPlan(cleaned,source.geometry());var deck=V66Fixtures.deck(wall,1);
        var out=new CasingPlanner(LoadingGroupPolicy.DEFAULT,CANDIDATES,REF).initial(deck,0,accepted,V66Fixtures.obstacles(deck,length),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,length==0?openIncumbent:null);
        record(name,1,1,wall,length,"FIXED_SET",PlacementStrategy.AUTO,accepted,out);
    }
    private static void writeConfig(Path target)throws Exception {
        try(var out=new PrintWriter(Files.newBufferedWriter(target))){
            out.println("{\"coordinate_system\":\"bow Z=0, stern +Z; mm/kg\",\"rectangle_order\":[\"minX_mm\",\"maxX_mm\",\"minZ_mm\",\"maxZ_mm\"],\"driving_restriction\":\"STRAIGHT_LANE_CONSERVATIVE\",\"wall_gap_default_mm\":300,\"wall_gap_comparison_mm\":600,\"internal_bulkheads\":[],\"path_validation\":\"STRAIGHT_LANE_ONLY\",\"reference_weight_kg\":175277,\"target_x_mm\":0,\"target_z_mm\":22335,\"clearance_policy\":{\"vehicle_mm\":600,\"casing_side_mm\":600,\"casing_rear_mm\":600,\"stair_entrance_minus_z_mm\":1000},\"layouts\":[");
            var d=V66Fixtures.deck(300,1);
            for(int len:new int[]{0,3000,5000,7000}){
                if(len==0)out.print("{\"id\":\"OPEN\",\"obstacles\":[]}");
                else{var o=V66Fixtures.obstacles(d,len).getFirst();var p=o.physical();var z=o.noParking(d);out.printf(Locale.ROOT,"{\"id\":\"%s\",\"physical\":[%.1f,%.1f,%.1f,%.1f],\"no_parking\":[%.1f,%.1f,%.1f,%.1f],\"entrance_face\":\"-Z\"}",layout(len),p.minX(),p.maxX(),p.minZ(),p.maxZ(),z.minX(),z.maxX(),z.minZ(),z.maxZ());}
                out.println(len==7000?"":",");
            }
            out.println("]}");
        }
    }
    public static void main(String[] args)throws Exception {
        Path out=Path.of(args[0]);Files.createDirectories(out);writeConfig(out.resolve("layout-config.json"));
        try(var a=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")));var b=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));var c=new PrintWriter(Files.newBufferedWriter(out.resolve("placement-results.csv")));var d=new PrintWriter(Files.newBufferedWriter(out.resolve("lane-results.csv")))){
            summary=a;legs=b;placements=c;lanes=d;
            summary.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,clearance_policy_id,phase,strategy,balance_objective,same_vehicle_set,input_count,placed_count,placed_ids,rejected_ids_and_reasons,loaded_kg,nominal_parking_area_m2,obstacle_union_area_m2,net_nominal_parking_area_m2,floor_area_ratio_gross,floor_area_ratio_net,voyage_max,voyage_mean,voyage_weighted_max,voyage_weighted_mean,max_abs_mx_kgm,max_abs_mz_kgm,worst_E_stop_order,worst_Ew_stop_order,lane_pattern,time_ms,explored_candidates,limit_reached,search_status,validation,path_validation,source_version");
            legs.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,clearance_policy_id,phase,strategy,balance_objective,stop_order,stop_id,active_ids,active_count,unloaded_ids,newly_loaded_ids,W_kg,Gx_mm,Gz_mm,Dx_mm,Dz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ewx,Ewz,Ew,reference_weight_kg");
            placements.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,y_mm,z_mm,rotation,fixed,loading_order");
            lanes.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,phase,strategy,balance_objective,lane,x_mm,width_mm,conservative_z_min_mm,conservative_z_max_mm,obstacle_ids,unused_width_mm,path_validation");
            for(int wall:new int[]{300,600})for(int length:new int[]{0,3000,5000,7000})for(int profile=0;profile<2;profile++){
                for(int type=0;type<3;type++)for(int extra=0;extra<2;extra++){
                    int n=new int[]{35,30,20}[type]+extra;String name="CAP_"+VehicleType.values()[type]+"_"+n;
                    for(var strategy:List.of(PlacementStrategy.CAPACITY_FIRST,PlacementStrategy.AUTO))admission(name,profile,1,wall,length,strategy);
                }
                for(double cap:new double[]{.8,1})for(String name:List.of("MIXED15","DEMAND_0","DEMAND_1","DEMAND_2","DEMAND_3","DEMAND_4","DEMAND_5","DEMAND_6"))
                    for(var strategy:List.of(PlacementStrategy.CAPACITY_FIRST,PlacementStrategy.AUTO))admission(name,profile,cap,wall,length,strategy);
                System.out.printf("PASS layout=%s wall=%d profile=%s rows=%d%n",layout(length),wall,V63Tests.profile(profile),rows);System.out.flush();
            }
            for(int wall:new int[]{300,600})for(int length:new int[]{0,3000,5000,7000})
                for(String name:List.of("MIXED15","DEMAND_1","DEMAND_2","DEMAND_3"))fixed(name,wall,length);
        }
        System.out.printf("TOTAL rows=%d validated=%d no_result=%d limited=%d candidates_per_case=%d%n",rows,validated,failures,limited,CANDIDATES);
    }
}
