package com.project.rampway.stowage;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.function.Consumer;
import static com.project.rampway.stowage.ReservationWitness.check;

/** Re-read exported CSV independently of the in-memory comparisons. */
public final class V72Summary {
    static String[] parse(String line) {
        var values=new ArrayList<String>();var field=new StringBuilder();boolean quoted=false;
        for(int j=0;j<line.length();j++) {
            char c=line.charAt(j);
            if(c=='"') {
                if(quoted && j+1<line.length() && line.charAt(j+1)=='"'){field.append(c);j++;}
                else quoted=!quoted;
            } else if(c==',' && !quoted){values.add(field.toString());field.setLength(0);}
            else field.append(c);
        }
        values.add(field.toString());
        check(!quoted,"CSV_QUOTE");
        return values.toArray(String[]::new);
    }
    static Path root;
    static void read(String file,Consumer<Map<String,String>> consumer)throws Exception {
        try(var reader=Files.newBufferedReader(root.resolve(file+".csv"))) {
            var header=parse(reader.readLine());String line;
            while((line=reader.readLine())!=null) {
                var a=parse(line);check(a.length==header.length,"COLUMNS "+file);
                var r=new HashMap<String,String>();
                for(int j=0;j<a.length;j++)r.put(header[j],a[j]);
                consumer.accept(r);
            }
        }
    }
    static double num(Map<String,String> m,String key){return Double.parseDouble(m.get(key));}
    static String run(Map<String,String> m) {return String.join(",",m.get("mode"),m.get("strategy"),m.get("K"),m.get("budget"));}
    static String key(Map<String,String> m) {return run(m)+","+m.get("fingerprint");}
    static String leg(Map<String,String> m){return key(m)+","+m.get("visit");}
    static int nlegs,nfixed,baseline,different,guards;
    static final Map<String,double[]> moments=new HashMap<>();
    static final Map<String,Double> peaks=new HashMap<>();
    static final Map<String,Double> times=new HashMap<>();
    static final Map<String,List<Map<String,String>>> groups=new TreeMap<>();
    static String metrics(List<Map<String,String>> runs,String col) {
        double[] a=runs.stream().mapToDouble(r->num(r,col)).sorted().toArray();int n=a.length;
        return ","+Arrays.stream(a).average().orElseThrow()+","+(a[(n-1)/2]+a[n/2])/2+","+a[n-1];
    }
    static long positive(List<Map<String,String>> rows,String col,double tol){
        return rows.stream().filter(r->num(r,col)>tol).count();
    }
    public static void main(String[] args)throws Exception {
        root=Path.of(args[0]);
        var ids=new HashSet<String>();
        read("fixture-integrity",r->{check(r.get("sha256").equals(V72Inputs.SHA) && r.get("replay").equals("PASS"),"INPUT");
            check(ids.add(r.get("fingerprint")),"DUP");});
        check(ids.size()==62,"COUNT");
        read("baseline-diff",r->{baseline++;if(Math.abs(num(r,"delta"))>1e-10)different++;});
        read("fixed-placement-validation",r->{nfixed++;check(r.get("before").equals(r.get("after")) && num(r,"missing")==0 && num(r,"duplicate")==0,"FIXED");});
        read("placement-results",r->{
            var a=moments.computeIfAbsent(leg(r),x->new double[4]);double w=num(r,"kg");
            a[0]+=w;a[1]+=w*num(r,"x")/1000;a[2]+=w*(num(r,"z")-28100)/1000;a[3]++;
            check(num(r,"yaw")==0 && num(r,"y")==0 && num(r,"x0")>=-5800 && num(r,"x1")<=5800 &&
                num(r,"z0")>=6600 && num(r,"z1")<=49600 && (num(r,"height")<=3000 || num(r,"z1")<=25100),"FOOTPRINT");
        });
        read("leg-results",r->{
            nlegs++;
            var a=moments.getOrDefault(leg(r),new double[4]);
            double ew=Math.hypot(a[1]/6.4,a[2]/22.1)/175277;
            check(a[0]==num(r,"W") && a[3]==num(r,"count") && Math.abs(a[1]-num(r,"Mx"))<1e-6 &&
                Math.abs(a[2]-num(r,"Mz"))<1e-6 && Math.abs(ew-num(r,"Ew"))<1e-10 &&
                Math.abs((a[0]==0?0:ew*175277/a[0])-num(r,"E"))<1e-10,"CSV_MOMENT");
            if(r.get("visit").equals("4"))check(a[0]==0 && ew==0,"TERMINAL");
            peaks.merge(key(r),ew,Math::max);
        });
        read("performance",r->times.put(key(r),num(r,"attributedMs")));
        read("search-results",r->{if(r.get("termination").equals("WALL_GUARD"))guards++;});
        read("balance-comparison",r->{
            check(ids.contains(r.get("fingerprint")) && r.get("requestedIds").equals(r.get("servedIds")) &&
                r.get("complete").equals("true") && r.get("valid").equals("true"),"INCOMPLETE");
            check(Math.abs(peaks.get(key(r))-num(r,"maxEw"))<1e-10,"PEAK");
            if(r.get("strategy").equals("VOYAGE_BALANCE"))check(num(r,"deltaEw")<=1e-10,"REGRESSION");
            r.put("ms",times.get(key(r)).toString());
            for(var dim:List.of("ALL","split","profile","fixture","fixtureProfile")) {
                var group=dim.equals("ALL")?"ALL":dim.equals("fixtureProfile")?r.get("fixture")+"_"+r.get("profile"):r.get(dim);
                groups.computeIfAbsent(run(r)+","+dim+","+group,k->new ArrayList<>()).add(r);
            }
        });
        check(nlegs==62*9*5 && baseline==62*4 && peaks.size()==62*9,"COVERAGE");
        try(var w=new PrintWriter(Files.newBufferedWriter(root.resolve("strategy-summary.csv")))) {
            var header="mode,strategy,K,budget,dimension,subset,requested,complete,reference,improved,tied,worse,maxEUp,maxMxUp,maxMzUp";
            var cols=List.of("maxEw","meanEw","maxE","maxAbsMx","maxAbsMz","ms");
            for(var col:cols)header+=",avg_"+col+",median_"+col+",worst_"+col;
            w.println(header);
            for(var e:groups.entrySet()) {
                var a=e.getValue();int n=a.size();
                long improved=a.stream().filter(r->num(r,"deltaEw")< -1e-10).count(),worse=positive(a,"deltaEw",1e-10);
                var s=e.getKey()+","+n+","+n+","+a.getFirst().get("baselineStrategy")+","+improved+","+(n-worse-improved)+","+worse+
                    ","+positive(a,"deltaMaxE",1e-10)+","+positive(a,"deltaMaxMx",1e-6)+","+positive(a,"deltaMaxMz",1e-6);
                for(var col:cols)s+=metrics(a,col);
                w.println(s);
            }
        }
        System.out.println("PASS CSV baseline="+baseline+" baselineDifferences="+different+" fixed="+nfixed+
            " departuresIncludingTerminal="+nlegs+" runs="+peaks.size()+" guards="+guards);
    }
}
