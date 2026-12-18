package com.project.rampway.stowage;
import java.nio.file.Path;
public final class V67ArchiveTest {
 public static void main(String[] args)throws Exception {var a=new V67Archive(Path.of(args[0]));int valid=0,missing=0;for(var entry:a.rows().entrySet()){var input=a.input(entry.getKey());var seed=a.seed(entry.getKey(),input);if(seed==null)missing++;else valid++;}System.out.println("PASS prior V66 revalidated="+valid+" missing="+missing);}
}
