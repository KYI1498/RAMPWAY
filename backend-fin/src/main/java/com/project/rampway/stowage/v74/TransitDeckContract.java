package com.project.rampway.stowage.v74;

import tools.jackson.databind.JsonNode;

/** The geometric transit model is limited to the certified STERN_40 layout. */
public final class TransitDeckContract {
    private TransitDeckContract() {}
    private static boolean n(JsonNode node,String field,double value) {
        return node.path(field).isNumber() && node.path(field).asDouble()==value;
    }
    private static boolean rectangle(JsonNode points,double x0,double x1,double z0,double z1) {
        if(!points.isArray() || points.size()!=4) return false;
        var corners=new java.util.HashSet<String>();
        for(var p:points) {
            if(!p.isArray() || p.size()!=2 || !p.get(0).isNumber() || !p.get(1).isNumber()) return false;
            double x=p.get(0).asDouble(),z=p.get(1).asDouble();
            if((x!=x0 && x!=x1) || (z!=z0 && z!=z1)) return false;
            corners.add(x+"/"+z);
        }
        return corners.size()==4;
    }
    public static boolean matches(JsonNode layout) {
        if(HeightZoneProfile.JOB!=HeightZoneProfile.STERN_40 || !"STERN_40".equals(layout.path("profile").asString())
                || !rectangle(layout.path("boundary"),-6400,6400,0,50200)
                || !rectangle(layout.path("parking_boundary"),-5800,5800,6600,49600)) return false;
        var c=layout.path("clearance");
        if(!n(c,"vehicle_mm",600) || !n(c,"wall_mm",600)) return false;
        var obstacles=layout.path("obstacles");
        if(!obstacles.isArray() || obstacles.size()!=1) return false;
        var o=obstacles.get(0); var ex=o.path("exclusion_zone");
        if(!"CASING".equals(o.path("type").asString()) || !n(o,"x_min_mm",-800) || !n(o,"x_max_mm",800)
                || !n(o,"z_min_mm",42900) || !n(o,"z_max_mm",49900) || !n(ex,"x_min_mm",-1400)
                || !n(ex,"x_max_mm",1400) || !n(ex,"z_min_mm",41900) || !n(ex,"z_max_mm",50200)) return false;
        var zones=layout.path("height_zones");
        if(!zones.isArray() || zones.size()!=2) return false;
        boolean bow=false,stern=false;
        for(var z:zones) {
            if("BOW_OPEN".equals(z.path("id").asString())) bow=n(z,"z_min_mm",6600)&&n(z,"z_max_mm",30120)&&n(z,"max_height_mm",4500);
            if("STERN_RESTRICTED".equals(z.path("id").asString())) stern=n(z,"z_min_mm",30120)&&n(z,"z_max_mm",50200)&&n(z,"max_height_mm",3000);
        }
        return bow && stern;
    }
}
