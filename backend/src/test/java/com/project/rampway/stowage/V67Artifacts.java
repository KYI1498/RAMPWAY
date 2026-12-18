package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 결과 키와 불변 clearance·예산 설정을 기록한다. */
public final class V67Artifacts {
 static void add(Path p,Map<String,String> fields)throws Exception {
  if(!Files.exists(p))return;var lines=Files.readAllLines(p);if(lines.isEmpty())return;
  var header=new HashSet<>(V65Replay.parse(lines.getFirst()));var add=new LinkedHashMap<String,String>();fields.forEach((k,v)->{if(!header.contains(k))add.put(k,v);});
  if(add.isEmpty())return;var amended=new ArrayList<String>();amended.add(lines.getFirst()+","+String.join(",",add.keySet()));String suffix=","+String.join(",",add.values());
  for(int i=1;i<lines.size();i++)amended.add(lines.get(i)+suffix);Files.write(p,amended);
 }
 public static void main(String[] args)throws Exception {
  Path prior=Path.of(args[0]),out=Path.of(args[1]);String json=Files.readString(prior).strip();
  if(!json.contains("\"casing_side_mm\":600")||!json.contains("\"casing_rear_mm\":600")||!json.contains("\"stair_entrance_minus_z_mm\":1000")||!json.endsWith("}"))throw new IllegalArgumentException("Prior clearance policy mismatch");
  String extra=",\"version\":\"V6.7\",\"minimum_bulkhead_mm\":600,\"search\":{\"candidate_unit\":\"engine_plan_call\",\"cumulative_budgets\":[450,1000,3000,10000],\"resume\":true,\"time_limit\":null,\"seed\":null,\"max_lanes\":5},\"fixed_set_refinement\":{\"z_step_mm\":250,\"max_passes\":8,\"proposal_limit\":100000}}";
  Files.writeString(out.resolve("layout-config.json"),json.substring(0,json.length()-1)+extra);
  var common=new LinkedHashMap<String,String>();common.put("clearance_policy_id","DIR_600_600_1000");common.put("seed","N/A");
  for(String name:List.of("test-results.csv","leg-results.csv","placement-results.csv","lane-results.csv","clearance-validation.csv","clearance-unit-results.csv","search-budget-results.csv","regression-comparison.csv","v65-fixed-comparison.csv","v65-fixed-leg-results.csv","v65-fixed-placement-results.csv","open-dominance.csv","refinement-results.csv","refinement-placement-results.csv","refinement-leg-results.csv","refinement-lane-results.csv","refinement-clearance-validation.csv","strategy-results.csv"))add(out.resolve(name),common);
  var fixed=new LinkedHashMap<String,String>();fixed.put("profile","PDF_REFERENCE");fixed.put("cap_ratio","1.00");fixed.put("wall_gap_mm","300");fixed.put("strategy","AUTO");fixed.put("phase","FIXED_V65");
  for(String name:List.of("v65-fixed-leg-results.csv","v65-fixed-placement-results.csv","open-dominance.csv"))add(out.resolve(name),fixed);
  var refine=new LinkedHashMap<String,String>();refine.put("cap_ratio","1.00");refine.put("wall_gap_mm","300");refine.put("phase","FIXED_SET_REFINEMENT");for(String name:List.of("refinement-results.csv","refinement-placement-results.csv","refinement-leg-results.csv","refinement-lane-results.csv","refinement-clearance-validation.csv"))add(out.resolve(name),refine);
  System.out.println("PASS artifact metadata and hard-clearance configuration");
 }
}
