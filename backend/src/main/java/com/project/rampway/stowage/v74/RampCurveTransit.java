package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import tools.jackson.databind.JsonNode;

/** Geometric fallback for a turn beginning on the ramp. Coordinates are centered deck mm.
 * The cubic segments are checked continuously using a conservative displacement bound.
 * Steering radius, ramp loading and operating clearance require separate certification. */
public final class RampCurveTransit {
    public record Knot(double x, double z, double heading) {}
    private record P(double x, double z) {}
    private RampCurveTransit() {}

    public static String eventDigest(JsonNode event) {
        String data=String.join("/", "CUBIC_RAMP_SWEEP_V1",event.path("reservationVehicleId").asString(),
                event.path("action").asString(),event.path("snapshotHash").asString(),
                event.path("lengthMm").asString(),event.path("widthMm").asString(),event.path("heightMm").asString(),
                event.path("xMm").asString(),event.path("yMm").asString(),event.path("waypoints").toString());
        try {return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(data.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException ex) {throw new IllegalStateException(ex);}
    }

    /** Reconstruct and check the exact server-issued curve for the ramp-only guard. */
    public static String validateEvent(JsonNode event,JsonNode layout,double width,double length) {
        if(!TransitDeckContract.matches(layout) || !"CUBIC_RAMP_SWEEP_V1".equals(event.path("transitCurvePolicy").asString())
                || !"GEOMETRY_ONLY_V1".equals(event.path("transitClearancePolicy").asString())
                || !event.path("waypoints").isArray() || event.path("waypoints").size()>128
                || !eventDigest(event).equals(event.path("digest").asString())) return "CURVE_INVALID";
        var ramp=layout.path("ramps").path(0);
        if(!ramp.path("x_center_mm").isNumber() || !ramp.path("width_mm").isNumber()
                || !ramp.path("length_mm").isNumber() || ramp.path("z_mm").asDouble(Double.NaN)!=0
                || ramp.path("width_mm").asDouble()!=width || ramp.path("length_mm").asDouble()!=length)
            return "RAMP_GEOMETRY_REQUIRED";
        boolean board="BOARD".equals(event.path("action").asString());
        if(!board && !"UNLOAD".equals(event.path("action").asString())) return "CURVE_INVALID";
        var knots=new ArrayList<Knot>();
        for(var p:event.path("waypoints")) {
            if(!p.path("xMm").isNumber() || !p.path("yMm").isNumber() || !p.path("headingRad").isNumber())
                return "CURVE_INVALID";
            knots.add(new Knot(p.path("xMm").asDouble()-6400,p.path("yMm").asDouble(),p.path("headingRad").asDouble()));
        }
        if(!board) Collections.reverse(knots);
        if(knots.size()<2 || !event.path("xMm").isNumber() || !event.path("yMm").isNumber()
                || !event.path("lengthMm").isNumber() || !event.path("widthMm").isNumber()
                || !event.path("heightMm").isNumber()) return "CURVE_INVALID";
        try {
            var v=new StowageEngine.Vehicle(event.path("reservationVehicleId").asLong(),VehicleType.SMALL,
                    PriorityType.GENERAL,event.path("lengthMm").asInt(),event.path("widthMm").asInt(),
                    event.path("heightMm").asInt(),1,0,1);
            var car=new Car(v,event.path("xMm").asDouble()-6400,event.path("yMm").asDouble(),-1,List.of());
            double center=ramp.path("x_center_mm").asDouble();
            return validate(knots,car,List.of(),center-width/2,center+width/2,length);
        } catch(IllegalArgumentException ex) { return "CURVE_INVALID"; }
    }

    public static List<Knot> search(Car car, Collection<Car> active, double min, double max, double length) {
        double half=car.v().length()/2d, hw=car.v().width()/2d, lo=min+hw, hi=max-hw;
        if (!Double.isFinite(lo+hi+length) || lo>hi || length<=0 || car.z()<=half) return null;
        double from=-length-half, aligned=Math.max(lo,Math.min(hi,car.x()));
        for(double x0:new double[]{aligned,(min+max)/2,lo,hi,(3*lo+hi)/4,(lo+3*hi)/4})
            for(double f:new double[]{0,.15,.3,.5,.75,1})
                for(double tail:new double[]{0,.05,.15}) {
                    double start=from+(half-from)*f, end=car.z()-(car.z()-start)*tail;
                    if(end<=start) continue;
                    var knots=make(x0,start,end,from,car.x(),car.z());
                    if(validate(knots,car,active,min,max,length)==null) return knots;
                }
        return null;
    }

    private static List<Knot> make(double x0,double start,double end,double from,double x1,double to) {
        var zs=new TreeSet<Double>(); zs.add(from); zs.add(to); zs.add(start); zs.add(end);
        for(int i=1;i<32;i++) zs.add(start+(end-start)*i/32d);
        var out=new ArrayList<Knot>();
        for(double z:zs) {
            double t=Math.max(0,Math.min(1,(z-start)/(end-start))), t2=t*t, t3=t2*t;
            double s=10*t3-15*t3*t+6*t3*t2;
            double d=(30*t2-60*t3+30*t2*t2)/(end-start);
            out.add(new Knot(z==to?x1:x0+(x1-x0)*s,z,Math.atan((x1-x0)*d)));
        }
        return List.copyOf(out);
    }

    /** Null means geometry passed. Knots must be in boarding order, including the approach. */
    public static String validate(List<Knot> knots,Car car,Collection<Car> active,double min,double max,double length) {
        if(knots==null || knots.size()<2 || !Double.isFinite(min+max+length) || min>=max || length<=0)
            return "CURVE_INVALID";
        var v=car.v(); double hw=v.width()/2d,hl=v.length()/2d,radius=Math.hypot(hw,hl);
        var first=knots.getFirst();var last=knots.getLast();
        if(first.z()!=-length-hl || first.heading()!=0 || last.x()!=car.x() || last.z()!=car.z() || Math.abs(last.heading())>1e-12)
            return "CURVE_ENDPOINT";
        if(v.height()<=0 || v.height()>4500) return "HEIGHT_LIMIT";
        for(int i=1;i<knots.size();i++) {
            var a=knots.get(i-1);var b=knots.get(i);double dz=b.z-a.z;
            if(!Double.isFinite(a.x+a.z+a.heading+b.x+b.z+b.heading) || dz<=0 ||
                    Math.abs(a.heading)>=Math.PI/2 || Math.abs(b.heading)>=Math.PI/2) return "CURVE_INVALID";
            double[] x={a.x,a.x+dz*Math.tan(a.heading)/3,b.x-dz*Math.tan(b.heading)/3,b.x};
            double d0=3*(x[1]-x[0])/dz,d1=3*(x[2]-x[1])/dz,d2=3*(x[3]-x[2])/dz;
            double rate=Math.max(Math.abs(d0),Math.max(Math.abs(d1),Math.abs(d2)));
            double second=2*Math.max(Math.abs(d1-d0),Math.abs(d2-d1))/dz;
            int n=Math.max(1,(int)Math.ceil(dz/20));
            if(n>10000) return "CURVE_INVALID";
            // Bound translation plus rotation of every footprint point between midpoint and interval ends.
            double eps=(Math.hypot(1,rate)+radius*second)*dz/n/2+1e-6;
            for(int j=0;j<n;j++) {
                double t=(j+.5)/n,u=1-t,z=a.z+dz*t;
                double cx=u*u*u*x[0]+3*u*u*t*x[1]+3*u*t*t*x[2]+t*t*t*x[3];
                double slope= u*u*d0+2*u*t*d1+t*t*d2, angle=Math.atan(slope);
                var p=rectangle(cx,z,hw,hl,angle);
                var ramp=clip(clip(p,-length-eps,true),eps,false);
                for(var q:ramp) if(q.x<min+eps || q.x>max-eps) return "RAMP_GATE_PATH_OUTSIDE";
                for(var q:clip(p,-eps,true)) if(q.x< -6400+eps || q.x>6400-eps) return "WALL";
                for(var q:p) if(q.z>50200-eps || (v.height()>3000 && q.z>30120-eps)) return "HEIGHT_OR_STERN";
                if(separation(p,rectangle(0,46400,800,3500,0))<=eps) return "CASING";
                for(var o:active) if(o.v().id()!=v.id() &&
                        separation(p,rectangle(o.x(),o.z(),o.v().width()/2d,o.v().length()/2d,0))<=eps)
                    return "VEHICLE_COLLISION:"+o.v().id();
            }
        }
        return null;
    }
    private static List<P> rectangle(double x,double z,double hw,double hl,double a) {
        double s=Math.sin(a),c=Math.cos(a);var p=new ArrayList<P>();
        for(int[] uv:new int[][]{{-1,-1},{1,-1},{1,1},{-1,1}})
            p.add(new P(x+uv[0]*hw*c+uv[1]*hl*s,z-uv[0]*hw*s+uv[1]*hl*c));
        return p;
    }
    private static List<P> clip(List<P> p,double z,boolean above) {
        var out=new ArrayList<P>();
        for(int i=0;i<p.size();i++) {
            var a=p.get(i);var b=p.get((i+1)%p.size());
            boolean aa=above?a.z>=z:a.z<=z,bb=above?b.z>=z:b.z<=z;
            if(aa)out.add(a);
            if(aa!=bb) {double t=(z-a.z)/(b.z-a.z);out.add(new P(a.x+t*(b.x-a.x),z));}
        }
        return out;
    }
    private static double separation(List<P> a,List<P> b) {
        double max=Double.NEGATIVE_INFINITY;
        for(var p:List.of(a,b)) for(int i=0;i<2;i++) {
            double dx=p.get(i+1).x-p.get(i).x,dz=p.get(i+1).z-p.get(i).z,n=Math.hypot(dx,dz);
            double ax=-dz/n,az=dx/n,al=Double.POSITIVE_INFINITY,ah=Double.NEGATIVE_INFINITY,
                    bl=Double.POSITIVE_INFINITY,bh=Double.NEGATIVE_INFINITY;
            for(var q:a){double v=q.x*ax+q.z*az;al=Math.min(al,v);ah=Math.max(ah,v);}
            for(var q:b){double v=q.x*ax+q.z*az;bl=Math.min(bl,v);bh=Math.max(bh,v);}
            max=Math.max(max,Math.max(al-bh,bl-ah));
        }
        return max;
    }
}
