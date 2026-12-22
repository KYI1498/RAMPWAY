package com.project.rampway.stowage.v74.model;

import com.project.rampway.stowage.v74.voyage.OperationalVoyage;

import com.project.rampway.stowage.v74.*;
import java.util.List;
public record BoardingQueueSnapshot(String schemaVersion,String algorithmVersion,String voyageId,String voyageStopId,
 int visitOrder,String issuedPlanRef,Long planRevision,String queueVersion,long stateRevision,String profileId,
 String geometryFingerprint,String manifestFingerprint,String phase,String readiness,List<Item> boardingQueue,
 String nextVehicleId,Integer nextLoadingOrder,OperationalVoyage.Ticket nextTicket,
 int totalToBoard,int confirmedBoardedCount,int pendingBoardingCount){
 public BoardingQueueSnapshot { boardingQueue=List.copyOf(boardingQueue); }
 public record Item(String reservationVehicleId,int loadingOrder,int eventOrder,int sequence,String eventKey,
   String issuedProofHash,String vehicleType,String plateNumber,double weightKg,int lengthMm,int widthMm,
   int heightMm,double xMm,double yMm,int rotationDeg,String status){}
}
