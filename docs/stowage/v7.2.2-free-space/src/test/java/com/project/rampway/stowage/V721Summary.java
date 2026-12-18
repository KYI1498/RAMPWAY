package com.project.rampway.stowage;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.ReservationWitness.check;
import static com.project.rampway.stowage.V72Summary.*;

public final class V721Summary {
    static String identity(Map<String,String> r) {return key(r)+","+r.get("phase")+","+r.get("visit");}
    static String stats(List<Map<String,String>> rows,String col) {
        var a=rows.stream().mapToDouble(m->num(m,col)).sorted().toArray();int n=a.length;
        return ","+Arrays.stream(a).average().orElseThrow()+","+(a[n/2]+a[(n-1)/2])/2+","+a[n-1];
    }
    static int runs,locked,checks,events,transitions,stops,groupsCount;
    static final Map<String,double[]> weight=new HashMap<>();
    static final Map<String,Double> mx=new HashMap<>(),ew=new HashMap<>(),cost=new HashMap<>();
    static final Map<String,List<Map<String,String>>> table=new TreeMap<>();
    static long count(List<Map<String,String>> rows,String col,String val){return rows.stream().filter(r->val.equals(r.get(col))).count();}
    public static void main(String[] args)throws Exception {
        V72Summary.root=Path.of(args[0]);
        read("fixture-integrity",r->{locked++;check(r.get("sha256").equals(V72Inputs.SHA) && r.get("status").equals("PASS"),"LOCK");});
        read("placement-results",r->{
            double[] a=weight.computeIfAbsent(identity(r),x->new double[3]);
            double w=num(r,"kg");a[0]+=w;a[1]+=w*num(r,"x")/1000;a[2]+=w*(num(r,"z")-28100)/1000;
            check(num(r,"x0")>=-5800 && num(r,"x1")<=5800 && num(r,"z0")>=6600 && num(r,"z1")<=49600 &&
                num(r,"y")==0 && num(r,"yaw")==0 && (num(r,"height")<=3000||num(r,"z1")<=25100),"BOUNDARY");
        });
        read("leg-results",r->{
            String lookup=key(r)+","+r.get("phase")+","+r.get("order");
            var a=weight.getOrDefault(lookup,new double[3]);
            double e=Math.hypot(a[1]/6.4,a[2]/22.1)/175277;
            check(a[0]==num(r,"W") && a[0]<=175277 && Math.abs(a[1]-num(r,"Mx"))<1e-6 &&
                Math.abs(a[2]-num(r,"Mz"))<1e-6 && Math.abs(e-num(r,"Ew"))<1e-10,"MOMENT");
            if(r.get("order").equals("4"))check(a[0]==0,"TERMINAL");
            mx.merge(key(r),Math.abs(a[1]),Math::max);ew.merge(key(r),e,Math::max);stops++;
        });
        read("zone-access-results",r->{events++;
            check("GEOMETRIC_ACCESS_ONLY".equals(r.get("proof")) && ("EMPTY".equals(r.get("clearance")) || num(r,"clearance")>=600),"SWEEP");
            if(r.get("path").split("Point").length>3)transitions++;
        });
        read("fixed-placement-validation",r->{checks++;check(r.get("before").equals(r.get("after")) &&
            num(r,"missing")==0 && num(r,"duplicate")==0,"FIXED");});
        read("performance",r->cost.put(key(r),num(r,"attributedMs")));
        read("balance-comparison",r->{
            check("true".equals(r.get("valid")) && "true".equals(r.get("complete")) &&
                r.get("requestedIds").equals(r.get("servedIds")),"FULL");
            check(Math.abs(mx.get(key(r))-num(r,"Ax"))<1e-6 && Math.abs(ew.get(key(r))-num(r,"maxEw"))<1e-10,"SCORE");
            if(r.get("strategy").endsWith("PROTECTED")||r.get("strategy").equals("ZONE_STRICT"))
                check(num(r,"deltaAx")<=1e-6 && num(r,"deltaEw")<=1e-10,"PROTECTION");
            if(r.get("strategy").equals("ZONE_STRICT"))check(num(r,"perLegMxUp")==0,"PER_LEG");
            runs++;r.put("ms",cost.get(key(r)).toString());
            for(String dim:List.of("ALL","split","profile","fixture","fixtureProfile")) {
                String label=dim.equals("ALL")?dim:dim.equals("fixtureProfile")?r.get("fixture")+"_"+r.get("profile"):r.get(dim);
                table.computeIfAbsent(run(r)+","+dim+","+label,x->new ArrayList<>()).add(r);
            }
        });
        check(runs==62*13 && locked==62,"COVERAGE");
        try(var w=new PrintWriter(Files.newBufferedWriter(root.resolve("strategy-summary.csv")))){
            String header="mode,strategy,K,budget,dimension,subset,requested,complete,zoned,improved,tied,worse,AxUp,AzUp,anyLegMxUp";
            var cols=List.of("maxEw","meanEw","maxE","Ax","Az","ms");
            for(var col:cols)header+=",avg_"+col+",median_"+col+",worst_"+col;
            w.println(header);
            for(var pair:table.entrySet()) {
                var a=pair.getValue();int n=a.size();long up=positive(a,"deltaEw",1e-10),down=a.stream().filter(r->num(r,"deltaEw")< -1e-10).count();
                String s=pair.getKey()+","+n+","+n+","+count(a,"layoutType","ZONE")+","+down+","+(n-up-down)+","+up+
                    ","+positive(a,"deltaAx",1e-6)+","+positive(a,"deltaAz",1e-6)+","+positive(a,"perLegMxUp",0);
                for(var col:cols)s+=stats(a,col);
                w.println(s);
            }
        }
        System.out.println("PASS CSV locks="+locked+" runs="+runs+" stops="+stops+" fixed="+checks+" events="+events+" corridorEvents="+transitions);
    }
}

