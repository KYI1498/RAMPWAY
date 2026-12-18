package com.project.rampway.stowage;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;
public final class V681Fingerprint {
 public static void main(String[] args)throws Exception{
  var rows=new ArrayList<String>();rows.add("scenario,profile,input_count,input_fingerprint_sha256");var names=new ArrayList<>(V681Experiment.SCENARIOS);names.add("FIXED9");
  for(int profile=0;profile<2;profile++)for(String name:names){var input=V681Experiment.input(name,profile);String canonical=input.stream().sorted(Comparator.comparingLong(StowageEngine.Vehicle::id)).map(Object::toString).collect(Collectors.joining("\n"));var hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));rows.add(name+","+V63Tests.profile(profile)+","+input.size()+","+hash);}
  Files.write(Path.of(args[0]),rows);System.out.println("PASS input fingerprints="+(rows.size()-1));
 }
}
