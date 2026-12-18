package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** Derives all physical and area metadata from the same configuration used by planners. */
public final class V681Geometry {
 public static void main(String[] args)throws Exception{
  var lines=new ArrayList<String>();lines.add("layout_id,width_mm,length_mm,maneuver_mm,wall_mm,vehicle_gap_mm,casing_width_mm,casing_length_mm,casing_x_min,casing_x_max,casing_z_min,casing_z_max,zone_x_min,zone_x_max,zone_z_min,zone_z_max,height_start_mm,height_max_mm,target_z_mm,x_norm_mm,z_norm_mm,reference_kg,gross_area_m2,nominal_area_m2,obstacle_area_m2,nominal_ex_obstacle_m2,geometric_area_m2,open_area_m2,covered_area_m2");
  for(String model:List.of("LEGACY_DECK_50","DECK_B_HEIGHT_OFF","DECK_B")){
   var d=V681Experiment.deck(model,1);var o=V671Layout.defaultCasing(d).getFirst();var z=o.noParking(d);double left=-d.width()/2.0+d.wall(),right=d.width()/2.0-d.wall(),front=d.maneuver()+d.wall(),rear=d.length()-d.wall();
   double gross=d.width()*(double)d.length()/1e6,nominal=d.width()*(double)(d.length()-d.maneuver())/1e6,unavailable=z.areaSquareMetres();
   double allowed=(right-left)*(rear-front)/1e6;double overlapX=Math.max(0,Math.min(right,z.maxX())-Math.max(left,z.minX()));double overlapZ=Math.max(0,Math.min(rear,z.maxZ())-Math.max(front,z.minZ()));double geom=allowed-overlapX*overlapZ/1e6;
   double split=d.length()/2.0,open=(right-left)*(Math.min(rear,split)-front)/1e6;double openIntersection=overlapX*Math.max(0,Math.min(Math.min(rear,split),z.maxZ())-Math.max(front,z.minZ()))/1e6;open-=openIntersection;
   lines.add(String.format(Locale.ROOT,"%s,%d,%d,%d,%d,%d,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%s,%s,%.3f,%.3f,%.3f,%.3f,%.5f,%.5f,%.5f,%.5f,%.5f,%.6f,%.6f",model,d.width(),d.length(),d.maneuver(),d.wall(),d.gap(),o.physical().maxX()-o.physical().minX(),o.physical().maxZ()-o.physical().minZ(),o.physical().minX(),o.physical().maxX(),o.physical().minZ(),o.physical().maxZ(),z.minX(),z.maxX(),z.minZ(),z.maxZ(),model.endsWith("HEIGHT_OFF")?"N/A":Double.toString(split),model.endsWith("HEIGHT_OFF")?"N/A":"3000",BalancePolicy.targetZ(d),BalancePolicy.xNorm(d),BalancePolicy.zNorm(d),175277.0,gross,nominal,unavailable,nominal-unavailable,geom,open,geom-open));
  }
  Files.write(Path.of(args[0]),lines);System.out.println("PASS geometry and evaluation parameters layouts="+(lines.size()-1));
 }
}
