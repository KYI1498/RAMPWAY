package com.project.rampway.stowage.v74;

import java.math.BigDecimal;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.ObjectMapper;

/** Registered planar geometry only. No slope, load or physical certification is inferred. */
public record RegisteredRampGeometry(double centerX, double z, double width, double length) {
    /** Center X is in the centered V7.4 frame. Layout may use centered or port-origin X. */
    public static RegisteredRampGeometry read(JsonNode layout) {
        var ramps=layout.path("ramps");
        if(!ramps.isArray() || ramps.size()!=1) return null;
        var r=ramps.get(0);
        if(!"BOW_RAMP".equals(r.path("id").asString()) || !r.path("x_center_mm").isNumber()
                || !r.path("z_mm").isNumber() || !r.path("width_mm").isNumber() || !r.path("length_mm").isNumber()) return null;
        var boundary=layout.path("boundary");
        if(!boundary.isArray() || boundary.isEmpty() || !boundary.get(0).isArray() || boundary.get(0).isEmpty()
                || !boundary.get(0).get(0).isNumber()) return null;
        double origin=boundary.get(0).get(0).asDouble();
        if(origin!= -6400 && origin!=0) return null;
        double x=r.path("x_center_mm").asDouble()-(origin==0?6400:0), z=r.path("z_mm").asDouble(),
                width=r.path("width_mm").asDouble(), length=r.path("length_mm").asDouble();
        if(!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(width) || !Double.isFinite(length)
                || z!=0 || width<=0 || length<=0 || x-width/2< -6400 || x+width/2>6400) return null;
        return new RegisteredRampGeometry(x,z,width,length);
    }
    public double minX() { return centerX-width/2; }
    public double maxX() { return centerX+width/2; }

    /** Copy DB metadata, translating only X into the engine's port-origin layout. */
    public static ArrayNode centeredToEngine(JsonNode layout,ObjectMapper json) {
        var out=json.createArrayNode();
        var ramps=layout.path("ramps");
        if(!ramps.isArray()) return out;
        for(var row:ramps) {
            if(!(row instanceof ObjectNode object)) throw new IllegalArgumentException("INVALID_RAMP");
            ObjectNode copy=object.deepCopy();
            if(copy.path("x_center_mm").isNumber())
                copy.put("x_center_mm",copy.path("x_center_mm").decimalValue().add(BigDecimal.valueOf(6400)));
            out.add(copy);
        }
        return out;
    }
}
