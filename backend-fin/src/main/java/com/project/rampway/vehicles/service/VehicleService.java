package com.project.rampway.vehicles.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.PageRequest;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.entity.Vehicle;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

// 로그인한 회원의 등록 차량을 관리
@Service
@Transactional(readOnly = true)
public class VehicleService {

    private final com.project.rampway.members.admin.service.AdminScopeService bookingScopes;
    private final VehicleRepository vehicleRepository;
    private final VehicleModelRepository vehicleModelRepository;
    private final MemberRepository memberRepository;
    private final Map<String, Long> approvedBookingModels;
    private final com.project.rampway.voyages.service.CustomerVoyageVisibility visibility;

    // 차량, 차량 모델, 회원 저장소를 생성자로 주입받음
    public VehicleService(
            VehicleRepository vehicleRepository,
            VehicleModelRepository vehicleModelRepository,
            MemberRepository memberRepository,
            BookingVehicleLookupProperties lookupProperties,
            com.project.rampway.members.admin.service.AdminScopeService bookingScopes,
            com.project.rampway.voyages.service.CustomerVoyageVisibility visibility
    ) {
        this.bookingScopes = bookingScopes;
        this.vehicleRepository = vehicleRepository;
        this.vehicleModelRepository = vehicleModelRepository;
        this.memberRepository = memberRepository;
        this.visibility = visibility;
        // 승인 목록을 등록 차량과 같은 기준으로 정규화해서 조회 시 동일한 번호판으로 비교한다.
        this.approvedBookingModels = lookupProperties.approvedVehicles().stream()
                .collect(Collectors.toUnmodifiableMap(vehicle -> normalizePlate(vehicle.plateNumber()),
                        BookingVehicleLookupProperties.ApprovedVehicle::vehicleModelId));
    }

    // 온라인 단일·다중 예약이 같은 소유권과 모델 식별 규칙을 사용한다.
    // plate는 정규화된 번호판이다. savedVehicleId를 지정하면 본인 차량만 허용하고 다른 번호판/모델 조합은 거절한다.
    public VehicleModel resolveBookingModel(SessionPrincipal actor, Long modelId, String plate, Long savedVehicleId) {
        if (savedVehicleId != null) {
            if (actor == null || actor.role() != Role.USER) throw ApiException.forbidden();
            var saved = vehicleRepository.findByIdAndMemberIdAndDeletedAtIsNull(savedVehicleId, actor.memberId())
                    .orElseThrow(VehicleService::invalidInput);
            if (!plate.equals(saved.getPlateNumber()) || (modelId != null && !modelId.equals(saved.getVehicleModelId()))) throw invalidInput();
            modelId = saved.getVehicleModelId();
        }
        if (modelId == null) throw invalidInput();
        return vehicleModelRepository.findById(modelId).orElseThrow(VehicleService::invalidInput);
    }

    // 본인 차량, 기관 공용 화이트리스트, 별도 승인 목록 순으로 모델을 조회한다.
    public VehicleDtos.LookupResult lookupForBooking(SessionPrincipal actor, VehicleDtos.Lookup request) {
        String plate = normalizePlate(request.plateNumber());
        boolean member = actor != null && actor.role() == Role.USER && actor.memberId() != null;
        boolean guest = actor != null && actor.role() == Role.GUEST && "CREATE".equals(actor.guestPurpose());
        if (!member && !guest) {
            return VehicleDtos.LookupResult.unmatched();
        }
        if (member) {
            var ownedModel = vehicleRepository
                    .findFirstByMemberIdAndPlateNumberAndDeletedAtIsNullOrderByIdDesc(actor.memberId(), plate)
                    .map(Vehicle::getVehicleModelIdReference)
                    .filter(this::hasFareClass);
            if (ownedModel.isPresent()) {
                return toLookupResult(ownedModel.get());
            }
        }

        // 기관 공용 차량만 공개하며 다른 회원의 등록 차량은 검색하지 않는다.
        var whitelistModels = vehicleRepository.findPublicWhitelistModelIds(plate, visibility.allowEstrDemo());
        if (whitelistModels.size() > 1) return VehicleDtos.LookupResult.unmatched();
        if (whitelistModels.size() == 1) {
            return vehicleModelRepository.findById(whitelistModels.getFirst()).filter(this::hasFareClass)
                    .map(this::toLookupResult).orElseGet(VehicleDtos.LookupResult::unmatched);
        }
        // 별도 승인 목록도 기존 계약을 위해 유지한다. 공간 자격은 예약 시 다시 검증한다.
        Long approvedModelId = approvedBookingModels.get(plate);
        if (approvedModelId == null) {
            return VehicleDtos.LookupResult.unmatched();
        }
        return vehicleModelRepository.findById(approvedModelId).filter(this::hasFareClass)
                .map(this::toLookupResult).orElseGet(VehicleDtos.LookupResult::unmatched);
    }

    // 관리자 예약용 차량 마스터 조회. 고객용 소유권 조회와 승인 번호판 설정을 사용하지 않는다.
    public VehicleDtos.AdminBookingVehicle lookupForAdminBooking(long actor, VehicleDtos.Lookup request) {
        return lookupForAdminBooking(actor, request, null);
    }

    public VehicleDtos.AdminBookingVehicle lookupForAdminBooking(long actor, VehicleDtos.Lookup request, Long boardingStopId) {
        // ADMIN/SUPER_ADMIN은 전체, FIELD_MANAGER/VESSEL_MANAGER는 선택 기항지의 활성 배정을 확인한다.
        // 차량 소유자의 회원 권한을 관리자 예약자에게 넘기거나 도서민 자격을 부여하지 않는다.
        if (actor <= 0) throw ApiException.forbidden();
        memberRepository.findById(actor)
                .filter(m -> "ACTIVE".equals(m.getStatus()) && m.getDeletedAt() == null
                    && java.util.Set.of(Role.ADMIN, Role.SUPER_ADMIN, Role.FIELD_MANAGER, Role.VESSEL_MANAGER).contains(m.getRole()))
                .orElseThrow(ApiException::forbidden);
        bookingScopes.requireBookingLookup(actor, boardingStopId);
        String plate = normalizePlate(request.plateNumber());
        var matches = vehicleRepository.findForAdminBooking(plate, PageRequest.of(0, 2));
        // 최대 두 건만 조회해 미등록과 중복 등록을 구분한다. 중복 번호판에서 임의 차량을 고르지 않는다.
        if (matches.isEmpty()) return VehicleDtos.AdminBookingVehicle.unmatched();
        if (matches.size() > 1) throw new AdminRequestException(
                HttpStatus.CONFLICT, "VEHICLE_PLATE_AMBIGUOUS",
                "동일 번호판의 활성 차량이 여러 대입니다. 차량 마스터를 확인해 주세요.");
        var vehicle = matches.getFirst();
        var model = vehicle.getVehicleModelIdReference();
        if (model == null) throw new AdminRequestException(
                HttpStatus.CONFLICT, "VEHICLE_MODEL_NOT_LINKED",
                "차량은 등록되어 있지만 모델이 연결되지 않았습니다. 차량 마스터를 확인해 주세요.");
        // matched는 차량·모델 연결 성공이다. maxWeightKg가 비어 있으면 이후 예약 검사는 계속 거절된다.
        return new VehicleDtos.AdminBookingVehicle(true, vehicle.getId(), plate, model.getId(), model.getModelName(),
                vehicle.getVehicleType(), vehicle.getLengthMm(), vehicle.getWidthMm(), vehicle.getHeightMm(),
                vehicle.getCurbWeightKg(), model.getMaxWeightKg(), model.getFareClassCode());
    }

    // 모델을 알아도 연결된 운임 분류가 없으면 예매 조회에서는 미매칭으로 표시한다.
    private boolean hasFareClass(VehicleModel model) {
        return model.getFareClassCode() != null && !model.getFareClassCode().isBlank();
    }

    private VehicleDtos.LookupResult toLookupResult(VehicleModel model) {
        return new VehicleDtos.LookupResult(true, model.getId(), model.getModelName(), model.getFareClassCode());
    }

    // 같은 회원의 등록, 수정, 삭제가 동시에 진행되지 않도록 회원 행을 잠금
    private void lockActiveMember(Long memberId) {
        memberRepository.lockById(memberId)
                .filter(member -> "ACTIVE".equals(member.getStatus()) && member.getDeletedAt() == null)
                .orElseThrow(ApiException::unauthorized);
    }

    private Vehicle requireOwnedVehicle(Long memberId, Long vehicleId) {
        return vehicleRepository
                .findByIdAndMemberIdAndDeletedAtIsNull(vehicleId, memberId)
                .orElseThrow(this::notFound);
    }

    private VehicleModel requireModel(Long modelId) {
        if (modelId == null) {
            throw invalidInput();
        }
        return vehicleModelRepository.findById(modelId).orElseThrow(this::notFound);
    }

    // 입력 형식이 달라도 같은 번호판은 같은 값으로 저장함
    public static String normalizePlate(String plateNumber) {
        String normalized = plateNumber
                .replaceAll("[\\p{javaWhitespace}\\p{Z}-]+", "")
                .toUpperCase(Locale.ROOT);

        if (normalized.isEmpty() || normalized.length() > 20) {
            throw invalidInput();
        }
        return normalized;
    }

    // 본인의 등록 차량 중 다른 차량이 같은 번호판을 쓰고 있는지 확인함
    private void checkPlateAvailable(Long memberId, String plateNumber, Long currentVehicleId) {
        boolean duplicate = vehicleRepository
                .findFirstByMemberIdAndPlateNumberAndDeletedAtIsNullOrderByIdDesc(memberId, plateNumber)
                .filter(vehicle -> !Objects.equals(vehicle.getId(), currentVehicleId))
                .isPresent();

        if (duplicate) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록한 차량 번호입니다.");
        }
    }

    // 새 대표 차량을 지정하기 전에 기존 대표 차량의 지정을 먼저 해제하기
    private void clearOtherPrimary(Long memberId, Long currentVehicleId) {
        vehicleRepository.findByMemberIdAndIsPrimaryTrueAndDeletedAtIsNull(memberId)
                .filter(vehicle -> !Objects.equals(vehicle.getId(), currentVehicleId))
                .ifPresent(vehicle -> {
                    vehicle.changePrimary(false);
                    // DB의 대표 차량 유일성 제약에 맞춰 해제를 먼저 반영
                    vehicleRepository.flush();
                });
    }

    // 기존 다국어 입력 오류 코드를 사용
    private static ApiException invalidInput() {
        return new ApiException(ErrorCode.INVALID_INPUT, "차량 입력값을 확인해 주세요.");
    }

    // 미등록 차량과 타인 소유 차량을 같은 404로 처리
    private ApiException notFound() {
        return new ApiException(ErrorCode.HTTP_404);
    }

    // 내부 회원 ID를 제외한 차량 응답을 만듦
    private VehicleDtos.SavedVehicle toSavedVehicle(Vehicle vehicle) {
        VehicleModel model = vehicle.getVehicleModelIdReference();

        return new VehicleDtos.SavedVehicle(
                vehicle.getId(),
                vehicle.getPlateNumber(),
                vehicle.getVehicleModelId(),
                vehicle.getVehicleType(),
                vehicle.getLengthMm(),
                vehicle.getWidthMm(),
                vehicle.getHeightMm(),
                vehicle.getCurbWeightKg(),
                model == null ? null : model.getModelName(),
                vehicle.getIsPrimary()
        );
    }

    // 본인 차량 목록을 대표 차량 우선으로 10건씩 조회함
    public PageResponse<VehicleDtos.SavedVehicle> getMyVehicles(Long memberId, Integer page) {
        var vehicles = vehicleRepository
                .findByMemberIdAndDeletedAtIsNullOrderByIsPrimaryDescIdDesc(
                        memberId, ListPaging.request(page))
                .map(this::toSavedVehicle);

        return PageResponse.from(vehicles);
    }

    // 모델 규격을 복사해 본인의 차량을 등록함
    @Transactional
    public VehicleDtos.SavedVehicle registerMyVehicle(Long memberId, VehicleDtos.Save request) {
        lockActiveMember(memberId);

        String plateNumber = normalizePlate(request.plateNumber());
        checkPlateAvailable(memberId, plateNumber, null);
        VehicleModel model = requireModel(request.vehicleModelId());
        boolean primary = Boolean.TRUE.equals(request.isPrimary());

        if (primary) {
            clearOtherPrimary(memberId, null);
        }

        Vehicle vehicle = new Vehicle(memberId, plateNumber, model, primary);
        return toSavedVehicle(vehicleRepository.save(vehicle));
    }

    // 요청에 값이 있는 필드만 수정함
    @Transactional
    public VehicleDtos.SavedVehicle updateMyVehicle(
            Long memberId, Long vehicleId, VehicleDtos.Patch request
    ) {
        lockActiveMember(memberId);
        Vehicle vehicle = requireOwnedVehicle(memberId, vehicleId);

        if (request.plateNumber() != null) {
            String plateNumber = normalizePlate(request.plateNumber());
            checkPlateAvailable(memberId, plateNumber, vehicleId);
            vehicle.changePlateNumber(plateNumber);
        }

        if (request.vehicleModelId() != null
                && !Objects.equals(request.vehicleModelId(), vehicle.getVehicleModelId())) {
            vehicle.changeModel(requireModel(request.vehicleModelId()));
        }

        if (request.isPrimary() != null) {
            if (request.isPrimary()) {
                clearOtherPrimary(memberId, vehicleId);
            }
            vehicle.changePrimary(request.isPrimary());
        }

        return toSavedVehicle(vehicle);
    }

    // 과거 예약과의 관계를 보존하면서 내 차량 목록에서 제외함
    @Transactional
    public void deleteMyVehicle(Long memberId, Long vehicleId) {
        lockActiveMember(memberId);
        requireOwnedVehicle(memberId, vehicleId).delete(Instant.now());
    }
}
