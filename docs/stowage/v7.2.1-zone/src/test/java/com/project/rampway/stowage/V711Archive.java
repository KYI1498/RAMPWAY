package com.project.rampway.stowage;

import java.util.*;
import java.io.*;
import java.nio.file.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;

/** Build a portable, human-readable lock. verify mode never calls the search engine. */
public final class V711Archive {
    static List<Long> numbers(String s) {
        if(s.equals("[]")) return List.of();
        return Arrays.stream(s.substring(1,s.length()-1).split(", ")).map(Long::valueOf).toList();
    }
    static void emit(PrintWriter out,Object... a) {
        out.println(Arrays.stream(a).map(String::valueOf).collect(java.util.stream.Collectors.joining("\t")));
    }
    static void write(Path dir) throws Exception {
        try(var out=new PrintWriter(Files.newBufferedWriter(dir.resolve("normal-lock.tsv")));
            var history=new PrintWriter(Files.newBufferedWriter(dir.resolve("draft-history.csv")))) {
            history.println("fixture,stage,seed,profile,id,type,board,exit,kg,revision,reason");
            for(int kind=1;kind<=10;kind++) for(int seed:new int[]{91703,91704}) {
                var g=new V711Fixtures(kind,seed,0);
                var f=g.draft(null);
                for(var v:f.requests()) history.println(f.name()+","+(seed==91703?"PILOT":"FINAL")+","+seed+",LEGACY,"+
                    v.id()+","+v.type()+","+v.board()+","+v.exit()+","+v.kg()+","+(seed==91703?"pilot":"V711-r1")+
                    ",HOLDOUT_SEED_CHANGED_BEFORE_CERTIFICATION_DUPLICATE_NORMAL_08");
            }
            for(String line:Files.readAllLines(dir.resolve("scenario-manifest.csv"))) {
                if(!line.contains(",\"NORMAL\",")) continue;
                String[] r=line.replace("\"","").split(",");
                int kind=r[0].equals("S2")?0:Integer.parseInt(r[0].substring(7));
                var gen=new V711Fixtures(kind,Integer.parseInt(r[1]),r[2].equals("LEGACY")?0:1);
                var f=gen.draft(dir.resolve("regression/baseline"));
                var w=capture(f,gen.oracle(f));
                check(f.fingerprint().equals(r[4]) && w.fingerprint().equals(r[16]),"NONDETERMINISTIC");
                replay(f,w);
                emit(out,"FIXTURE",f.name(),f.seed(),f.revision(),f.profile(),f.fingerprint(),w.fingerprint());
                for(var stop:f.visits()) {
                    emit(out,"PORT",stop.order(),stop.port());
                    for(var v:stop.requests()) emit(out,"REQUEST",v.id(),v.type(),v.priority(),v.length(),v.width(),v.height(),v.kg(),v.board(),v.exit());
                }
                for(var e:w.visits()) {
                    var l=e.departure().layout();
                    emit(out,"EVENT",e.off(),e.on(),l.widths(),l.centers());
                    for(var p:e.departure().cars()) emit(out,"CAR",p.vehicle().id(),p.lane(),p.x(),p.z(),p.loadingOrder());
                    emit(out,"END_EVENT");
                }
                emit(out,"END_FIXTURE");
            }
            check(!out.checkError() && !history.checkError(),"WRITE");
        }
    }
    static void verify(Path dir)throws Exception {
        var manifest=Files.readAllLines(dir.resolve("scenario-manifest.csv"));
        var expected=new HashSet<String>();
        for(String line:manifest) if(line.contains(",\"NORMAL\",")) {
            var f=line.replace("\"","").split(",");
            check(expected.add(f[4]+"/"+f[16]),"DUPLICATE_CERTIFICATE");
        }
        int count=0,events=0,cars=0,fixed=0;
        String[] head=null;
        var ports=new ArrayList<String>();
        var requests=new LinkedHashMap<Long,Vehicle>();
        var visits=new ArrayList<Visit>();
        var ps=new ArrayList<Placement>();
        List<Long> off=null,on=null;
        Layout layout=null;
        for(String line:Files.readAllLines(dir.resolve("normal-lock.tsv"))) {
            var a=line.split("\t");
            switch(a[0]) {
                case "FIXTURE" -> {check(head==null,"NESTED");head=a;ports.clear();requests.clear();visits.clear();}
                case "PORT" -> {check(ports.size()==Integer.parseInt(a[1]),"ORDER");ports.add(a[2]);}
                case "REQUEST" -> {
                    var v=new Vehicle(Long.parseLong(a[1]),VehicleType.valueOf(a[2]),PriorityType.valueOf(a[3]),
                        Integer.parseInt(a[4]),Integer.parseInt(a[5]),Integer.parseInt(a[6]),Double.parseDouble(a[7]),
                        Integer.parseInt(a[8]),Integer.parseInt(a[9]));
                    check(requests.put(v.id(),v)==null,"DUPLICATE");
                }
                case "EVENT" -> {
                    check(layout==null,"ORDER");ps.clear();off=numbers(a[1]);on=numbers(a[2]);
                    layout=new Layout(numbers(a[3]).stream().map(Math::toIntExact).toList(),
                        Arrays.stream(a[4].substring(1,a[4].length()-1).split(", ")).map(Double::valueOf).toList());
                }
                case "CAR" -> {
                    check(layout!=null,"POSITION");
                    ps.add(new Placement(requests.get(Long.parseLong(a[1])),Integer.parseInt(a[2]),Double.parseDouble(a[3]),
                        Double.parseDouble(a[4]),a[5].equals("null")?null:Integer.valueOf(a[5])));
                }
                case "END_EVENT" -> {visits.add(new Visit(off,on,new State(layout,ps)));layout=null;events++;}
                case "END_FIXTURE" -> {
                    var route=new ArrayList<Stop>();
                    for(int j=0;j<ports.size();j++) {
                        final int i=j;
                        route.add(new Stop(i,ports.get(i),requests.values().stream().filter(v->v.board()==i).toList()));
                    }
                    var f=new Fixture(head[1],Long.parseLong(head[2]),head[3],head[4],route,State.empty());
                    var proof=new Proof(head[5],visits);
                    check(f.requests().size()==requests.size() && proof.fingerprint().equals(head[6])
                        && expected.remove(head[5]+"/"+head[6]),"PROOF_HASH");
                    var m=replay(f,proof);
                    fixed+=m.fixed();cars+=requests.size();count++;head=null;
                }
                default -> throw new IllegalArgumentException("FORMAT");
            }
        }
        check(head==null && layout==null && count>0 && expected.isEmpty(),"TRUNCATED");
        System.out.println("PASS LOCK fixtures="+count+" visits="+events+" reservations="+cars+" fixed="+fixed);
    }
    public static void main(String[] args)throws Exception {
        Path dir=Path.of(args[0]);
        if(args.length==2 && args[1].equals("build")) write(dir);
        verify(dir);
    }
}

