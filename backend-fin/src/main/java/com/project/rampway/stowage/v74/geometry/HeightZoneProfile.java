package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.space.ReservationWitness;

import com.project.rampway.stowage.v74.*;

/** One immutable job profile per JVM. No mutable process or thread overrides. */
public enum HeightZoneProfile {
 LEGACY_V73(25100,24500d/43000), STERN_45(30250,.45), STERN_40(30120,19480d/43000);
 public final int parkingStartMm=6600,parkingEndMm=49600,coveredMaxHeightMm=3000,openMaxHeightMm=4500;
 public final int heightBoundaryMm,openLengthMm;
 public final double coveredRatio;
 public final String geometryFingerprint;
 HeightZoneProfile(int boundary,double ratio){
  if(!(ratio>0&&ratio<1)||boundary<=parkingStartMm||boundary>=parkingEndMm||
     Math.abs(boundary-(parkingEndMm-(parkingEndMm-parkingStartMm)*ratio))>1e-8)
    throw new IllegalArgumentException("HEIGHT_PROFILE");
  heightBoundaryMm=boundary;coveredRatio=ratio;openLengthMm=boundary-parkingStartMm;
  geometryFingerprint=ReservationWitness.hash("V681-B/50200/12800/5800/600/1400/41900/175277/28100/"+
    parkingStartMm+"/"+parkingEndMm+"/"+name()+"/"+boundary+"/"+coveredMaxHeightMm+"/"+openMaxHeightMm);
 }
 public static final HeightZoneProfile JOB=valueOf(System.getProperty("rampway.height","STERN_40"));
 public String bind(String legacyKey){return this==LEGACY_V73?legacyKey:legacyKey+"/"+name()+"/"+geometryFingerprint;}
 public int limit(int height){return height>coveredMaxHeightMm?heightBoundaryMm:parkingEndMm;}
 public com.google.gson.JsonObject metadata(){
  var o=new com.google.gson.JsonObject();
  o.addProperty("profileId",name());o.addProperty("geometryFingerprint",geometryFingerprint);
  o.addProperty("parkingStartMm",parkingStartMm);o.addProperty("parkingEndMm",parkingEndMm);
  o.addProperty("coveredRatio",coveredRatio);o.addProperty("coveredRatioBasis","PARKING_LENGTH");
  if(this==STERN_40){o.addProperty("coveredWholeDeckRatio",0.4);o.addProperty("coveredWholeDeckStartMm",30120);}
  o.addProperty("heightBoundaryMm",heightBoundaryMm);
  o.addProperty("coveredMaxHeightMm",coveredMaxHeightMm);o.addProperty("openMaxHeightMm",openMaxHeightMm);
  return o;
 }
}
