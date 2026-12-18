package com.project.rampway.stowage;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** V6.4 CSV의 반올림된 구간 값을 재평가한다. 차량 좌표를 복원하지 않는다. */
public final class V65Replay {
    record Key(String scenario,String profile,String cap,String strategy) {}
    record Leg(int stop,double weight,double e,double ew,double mx,double mz) {}
    static List<String> parse(String line) {
        var fields=new ArrayList<String>(); var b=new StringBuilder();boolean quoted=false;
        for(int i=0;i<line.length();i++) {char c=line.charAt(i);
            if(c=='"') {if(quoted && i+1<line.length() && line.charAt(i+1)=='"'){b.append('"');i++;}else quoted=!quoted;}
            else if(c==','&&!quoted){fields.add(b.toString());b.setLength(0);}else b.append(c);
        }
        if(quoted)throw new IllegalArgumentException("Unclosed CSV quote");fields.add(b.toString());return fields;
    }
    static Map<String,String> row(List<String> header,String line) {
        var f=parse(line);if(f.size()!=header.size())throw new IllegalArgumentException("Column mismatch");
        var m=new LinkedHashMap<String,String>();for(int i=0;i<f.size();i++)m.put(header.get(i),f.get(i));return m;
    }
    static String csv(String value){return "\""+value.replace("\"","\"\"")+"\"";}
    static double num(Map<String,String> r,String name){double v=Double.parseDouble(r.get(name));if(!Double.isFinite(v))throw new IllegalArgumentException(name);return v;}
    static String join(List<String> fields){return fields.stream().map(V65Replay::csv).collect(java.util.stream.Collectors.joining(","));}
    public static void main(String[] args) throws Exception {
        Path summary=Path.of(args[0]),leg=Path.of(args[1]),out=Path.of(args[2]);
        double ref=Double.parseDouble(args[3]),width=Double.parseDouble(args[4]),length=Double.parseDouble(args[5]);
        if(!Double.isFinite(ref)||ref<=0||!Double.isFinite(width)||width<=0||!Double.isFinite(length)||length<=0)throw new IllegalArgumentException("Invalid reference");
        Files.createDirectories(out);
        var summaryLines=Files.readAllLines(summary);var legLines=Files.readAllLines(leg);
        var sh=parse(summaryLines.getFirst());var lh=parse(legLines.getFirst());
        var summaries=new LinkedHashMap<Key,Map<String,String>>();
        for(int i=1;i<summaryLines.size();i++){var r=row(sh,summaryLines.get(i));var k=new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("requested_strategy"));if(summaries.put(k,r)!=null)throw new IllegalStateException("Duplicate summary "+k);}
        var segments=new LinkedHashMap<Key,List<Leg>>();int extraStopRows=0;
        try(var w=Files.newBufferedWriter(out.resolve("replay-leg-results.csv"))) {
            w.write(legLines.getFirst()+",phase,reference_weight_kg,remaining_weight_ratio,Ewx,Ewz,Ew,replay_validation,balance_objective,candidate_source\n");
            for(int i=1;i<legLines.size();i++){
                var r=row(lh,legLines.get(i));var key=new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("strategy"));
                double weight=num(r,"W_kg"), e=num(r,"E"),ex=num(r,"Ex"),ez=num(r,"Ez"),mx=num(r,"Mx_kgm"),mz=num(r,"Mz_kgm");
                if(weight<0)throw new IllegalArgumentException("Negative weight");
                double wx=mx/(ref*width/2000.0),wz=mz/(ref*length/2000.0),ew=Math.hypot(wx,wz);
                if(Math.abs(ew-e*weight/ref)>1e-7||Math.abs(Math.hypot(ex,ez)-e)>2e-9)throw new IllegalStateException("Formula mismatch row "+i);
                int stop=Integer.parseInt(r.get("stop_order"));
                var list=segments.computeIfAbsent(key,k->new ArrayList<>());
                if(list.stream().anyMatch(x->x.stop()==stop))throw new IllegalStateException("Duplicate leg "+key+" stop="+stop);
                list.add(new Leg(stop,weight,e,ew,mx,mz));
                if(!summaries.containsKey(key)){if(!key.scenario().startsWith("STOP"))throw new IllegalStateException("Unmatched leg "+key);extraStopRows++;}
                w.write(legLines.get(i)+",CSV_REPLAY,"+ref+","+weight/ref+","+wx+","+wz+","+ew+",CSV_ONLY,CENTER_OFFSET,V64_CSV\n");
            }
        }
        int different=0, joinedLegs=0;
        try(var w=Files.newBufferedWriter(out.resolve("replay-results.csv"))) {
            w.write(summaryLines.getFirst()+",phase,reference_weight_kg,voyage_weighted_max,voyage_weighted_mean,worst_E_stop_order,worst_Ew_stop_order,max_abs_mx_stop_order,max_abs_mz_stop_order,replay_validation,balance_objective,candidate_source,same_vehicle_set\n");
            for(int i=1;i<summaryLines.size();i++){
                var r=row(sh,summaryLines.get(i));var key=new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("requested_strategy"));
                var list=segments.get(key);if(list==null||list.isEmpty())throw new IllegalStateException("Missing legs "+key);
                list.sort(Comparator.comparingInt(Leg::stop));joinedLegs+=list.size();
                var e=list.stream().max(Comparator.comparingDouble(Leg::e).thenComparing(x->-x.stop())).orElseThrow();
                var ew=list.stream().max(Comparator.comparingDouble(Leg::ew).thenComparing(x->-x.stop())).orElseThrow();
                var mx=list.stream().max(Comparator.comparingDouble((Leg x)->Math.abs(x.mx())).thenComparing(x->-x.stop())).orElseThrow();
                var mz=list.stream().max(Comparator.comparingDouble((Leg x)->Math.abs(x.mz())).thenComparing(x->-x.stop())).orElseThrow();
                double mean=list.stream().mapToDouble(Leg::ew).average().orElse(0);
                if(Math.abs(num(r,"voyage_max")-e.e())>2e-9)throw new IllegalStateException("Summary max mismatch "+key);
                double centerMean=list.stream().mapToDouble(Leg::e).average().orElse(0);
                if(Math.abs(num(r,"voyage_mean")-centerMean)>2e-9)throw new IllegalStateException("Summary mean mismatch "+key);
                if(e.stop()!=ew.stop())different++;
                w.write(summaryLines.get(i)+",CSV_REPLAY,"+ref+","+ew.ew()+","+mean+","+e.stop()+","+ew.stop()+","+mx.stop()+","+mz.stop()+",CSV_ONLY,CENTER_OFFSET,V64_CSV,true\n");
            }
        }
        System.out.println("PASS replay summary="+summaries.size()+" joined_legs="+joinedLegs+" extra_stop_legs="+extraStopRows+" changed_worst="+different);
    }
}
