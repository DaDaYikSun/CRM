package com.dadayiksun.crm.visit.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * visit 테이블 쓰기와 저장 검사에 필요한 조회 (C8 · C9 · C20).
 * pet(customer) · vaccine_type(cycle 규칙) · staff(auth)는 읽기만 한다 (K17 ②).
 */
public interface VisitRepository {

    /** 아이 상태 · 생년월일. 없는 아이면 빈 값. 저장 트랜잭션 동안 그 아이 행을 잠근다 (같은 날 중복 검사용) */
    Optional<Pet> pet(long petId);

    /** @param status ACTIVE · RAINBOW */
    record Pet(PetStatus status, LocalDate birthDate) {
    }

    /** 지금 고를 수 있는 접종 종류인지 (있고 is_active = 1, 선택지 C5와 같은 조건) */
    boolean isSelectableVaccineType(long vaccineTypeId);

    /** 같은 아이 · 같은 날 · 같은 서비스(접종이면 같은 종류) 기록이 이미 있는지 (#148 결정) */
    boolean existsSameDay(long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate);

    /** 같은 요청 번호로 이미 저장된 방문 (#625). 없으면 빈 값. 번호 칸이 NULL인 방문은 찾지 않는다 */
    Optional<Saved> findByRequestKey(String requestKey);

    /** 새 visit_id */
    long insert(Row row);

    /** 아이의 방문 줄, 서비스 종류로 거른다. 순서는 조립 자리가 정한다 */
    List<LineRow> lines(long petId, Collection<String> serviceTypes);

    /** 고칠 방문 한 줄. 수정 트랜잭션 동안 그 행을 잠근다 (같은 기록을 동시에 고쳐 이력이 엇갈리지 않게, #178). 없으면 빈 값 */
    Optional<EditTarget> forEdit(long visitId);

    /**
     * 메모 · 데려온 사람 번호를 고치고 is_edited = 1 (POL-DATA-006 · 007, #178). 날짜 · 종류는 고치지 않는다 (API 설계 3-5).
     * @param staffId 감사 칸 updated_by. 고친 직원 · 시간의 이력은 change_log에 따로 남긴다 (DB 설계 4-14)
     */
    void updateEdited(long visitId, String memo, String broughtByPhone, long staffId);

    /**
     * @param broughtByPhone 데려온 사람 번호, 숫자만 (FR-VIS-004, POL-REG-006). 없으면 null
     * @param requestKey 저장 요청 번호 (#625). 번호 없이 온 요청이면 null
     */
    record Row(long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate, String memo, long createdBy,
               LocalDateTime createdAt, String broughtByPhone, String requestKey) {
    }

    /** 요청 번호로 찾은 저장된 방문. 같은 요청의 재전송인지 내용을 맞춰 보는 데 쓴다 (#625) */
    record Saved(long visitId, long petId, ServiceType serviceType, Long vaccineTypeId, LocalDate visitDate, String memo,
                 String broughtByPhone) {
    }

    /** @param createdBy 기록한 직원 ([수정]을 보일지 판단, POL-DATA-006) */
    record LineRow(long visitId, ServiceType serviceType, String vaccineTypeName, LocalDate visitDate, String memo,
                   String staffName, LocalDateTime createdAt, boolean edited, long createdBy, String broughtByPhone) {
    }

    /** 고칠 수 있는지(본인 · 당일 · 역할) 판단과 이력의 전 값에 쓰는 칸 */
    record EditTarget(long visitId, ServiceType serviceType, String memo, String broughtByPhone, long createdBy,
                      LocalDateTime createdAt, boolean edited) {
    }
}
