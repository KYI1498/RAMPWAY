package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 케이싱 계획은 OPEN에서도 유효한지 확인해 제한 탐색의 비교 편향을 드러낸다. */
public final class V66OpenDominance {
 static List<Map<String,String>> read(Path p)throws Exception{var lines=Files.readAllLines(p);var h=V65Replay.parse(lines.getFirst());return lines.stream().skip(1).map(x->V65Replay.row(h,x)).toList();}
 static List<Double> doubles(String text){return Arrays.stream(text.substring(1,text.length()-1).split(",")).map(String::trim).map(Double::parseDouble).toList();}
 public static void main(String[] args)throws Exception {
  Path dir=Path.of(args[0]);var summary=read(dir.resolve("v65-fixed-comparison.csv"));var coords=read(dir.resolve("v65-fixed-placements.csv"));
  var lines=new ArrayList<String>();lines.add("scenario,casing_layout,fixed_count,casing_max_Ew,open_initial_max_Ew,open_with_casing_candidate_max_Ew,open_best_known_max_Ew,casing_better_than_original_open,open_candidate_validation,search_status,profile,cap_ratio,wall_gap_mm,phase,strategy,balance_objective,clearance_policy_id,seed");
  int count=0,underexplored=0;
  for(var row:summary) {
   if(row.get("layout_id").equals("OPEN")||!row.get("validation").equals("PASS"))continue;
   String name=row.get("scenario"),layout=row.get("layout_id");
   var open=summary.stream().filter(x->x.get("scenario").equals(name)&&x.get("layout_id").equals("OPEN")).findFirst().orElseThrow();
   var widths=doubles(row.get("lane_pattern")).stream().map(Double::intValue).toList();
   var centers=doubles(row.get("lane_centers_mm"));
   var deck=new StowageEngine.Deck(12175,38670,4500,6000,600,300,V63Tests.BUDGET,widths);
   var ps=new ArrayList<StowageEngine.Placement>();var original=V66V65Fixed.input(name);
   for(var item:coords)if(item.get("scenario").equals(name)&&item.get("layout_id").equals(layout)){
    long id=Long.parseLong(item.get("vehicle_id"));var v=original.stream().filter(x->x.id()==id).findFirst().orElseThrow();
    ps.add(new StowageEngine.Placement(v,Integer.parseInt(item.get("lane")),Double.parseDouble(item.get("x_mm")),Double.parseDouble(item.get("z_mm")),Integer.valueOf(item.get("loading_order"))));
   }
   var input=ps.stream().map(StowageEngine.Placement::vehicle).toList();double kg=input.stream().mapToDouble(StowageEngine.Vehicle::kg).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();
   var plan=new DynamicPlanner.Plan(deck,new StowageEngine.Result(List.copyOf(ps),List.of(),kg,mx));var geometry=new DeckGeometry(centers,List.of());
   new PlacementValidator().validate(plan,0,List.of(),input,geometry);
   double candidate=MassWeightedBalanceEvaluator.evaluate(plan,V63Tests.BUDGET,0).weightedMax();
   if(Math.abs(candidate-Double.parseDouble(row.get("voyage_weighted_max")))>1e-8)throw new AssertionError("score mismatch");
   double before=Double.parseDouble(open.get("voyage_weighted_max"));boolean better=candidate<before-1e-9;if(better)underexplored++;
   var result=new CasingPlanner(LoadingGroupPolicy.DEFAULT,3000,V63Tests.BUDGET).initial(V66Fixtures.deck(300,1),0,input,List.of(),PlacementStrategy.AUTO,BalanceObjective.MASS_WEIGHTED_MOMENT,true,new CasingPlanner.LayoutPlan(plan,geometry));
   double after=MassWeightedBalanceEvaluator.evaluate(result.result().plan(),V63Tests.BUDGET,0).weightedMax();
   if(after>candidate+1e-12)throw new AssertionError("OPEN lost valid candidate");
   lines.add(String.format(Locale.ROOT,"%s,%s,%d,%.9f,%.9f,%.9f,%.9f,%s,PASS,%s,PDF_REFERENCE,1.00,300,FIXED_V65,AUTO,MASS_WEIGHTED_MOMENT,DIR_600_600_1000,N/A",name,layout,ps.size(),candidate,before,after,Math.min(before,after),better,result.status()));count++;
  }
  Files.write(dir.resolve("open-dominance.csv"),lines);
  System.out.println("PASS casing plans validated in OPEN="+count+" better than original OPEN search="+underexplored);
 }
}
