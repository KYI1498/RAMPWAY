package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 保存된 유효 incumbent의 대수 및 같은 집합 점수가 유지됐는지 확인한다. */
public final class V67IncumbentTest {
 public static void main(String[] args)throws Exception {
  var archive=new V67Archive(Path.of(args[0]));var lines=Files.readAllLines(Path.of(args[1]));var h=V65Replay.parse(lines.getFirst());
  int preserved=0,same=0,recovered=0;
  for(int i=1;i<lines.size();i++){
   var now=V65Replay.row(h,lines.get(i));var key=V67Archive.key(now);var before=archive.rows().get(key);if(before==null)throw new AssertionError("missing prior");
   if(before.get("validation").equals("PASS")){
    if(Integer.parseInt(now.get("placed_count"))<Integer.parseInt(before.get("placed_count")))throw new AssertionError("lost count "+key);preserved++;
    if(now.get("placed_ids").equals(before.get("placed_ids"))){
     String metric=key.objective().equals("MASS_WEIGHTED_MOMENT")?"voyage_weighted_max":"voyage_max";
     if(Double.parseDouble(now.get(metric))>Double.parseDouble(before.get(metric))+1e-8)throw new AssertionError("same-set score regressed "+key);same++;
    }
   }else if(now.get("validation").equals("PASS"))recovered++;
  }
  System.out.println("PASS prior candidates="+preserved+" same-set score checks="+same+" previous missing recovered="+recovered);
 }
}
