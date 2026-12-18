package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 공개된 V6.4 CSV 검산값과 최악 구간을 확인한다. */
public final class V65ReplayCheck {
 public static void main(String[] args)throws Exception {
  var rows=Files.readAllLines(Path.of(args[0]));var header=V65Replay.parse(rows.getFirst());int checks=0;
  for(String scenario:List.of("DEMAND_1","DEMAND_2","MIXED15","CAP_SMALL_35","CAP_MEDIUM_30","CAP_LARGE_20")) {
   var row=rows.stream().skip(1).map(x->V65Replay.row(header,x)).filter(x->x.get("scenario").equals(scenario)
    &&x.get("profile").equals("PDF_REFERENCE")&&x.get("cap_ratio").equals("1.00")&&x.get("requested_strategy").equals("AUTO")).findFirst().orElseThrow();
   double[] expected=switch(scenario) {
    case "DEMAND_1"->new double[]{.040224948,.029386360,3,1};
    case "DEMAND_2"->new double[]{.168196960,.117394043,2,2};
    case "MIXED15"->new double[]{.081395474,.043300244,1,1};
    case "CAP_SMALL_35"->new double[]{.000028901,.000028901,0,0};
    case "CAP_MEDIUM_30"->new double[]{0,0,0,0};
    default->new double[]{.000015773,.000015773,0,0};
   };
   double max=Double.parseDouble(row.get("voyage_weighted_max")),mean=Double.parseDouble(row.get("voyage_weighted_mean"));
   if(Math.abs(max-expected[0])>1e-7||Math.abs(mean-expected[1])>1e-7||Integer.parseInt(row.get("worst_E_stop_order"))!=(int)expected[2]||Integer.parseInt(row.get("worst_Ew_stop_order"))!=(int)expected[3])throw new AssertionError(scenario);
   checks++;
  }
  System.out.println("PASS provided replay fixtures="+checks);
 }
}
