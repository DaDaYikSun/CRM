package com.dadayiksun.crm.contact.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.dadayiksun.crm.contact.domain.ConversionRule;
import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.contact.dto.ContactPanelResponse;
import com.dadayiksun.crm.cycle.domain.ContactState;
import com.dadayiksun.crm.visit.domain.ServiceType;

/**
 * 연락 패널 · 지난 연락 · 저장 검사에 필요한 값을 읽는 조회 전용 쿼리 (K17 ②).
 * guardian · pet(customer), schedule · vaccine_type(cycle), staff(auth)를 읽기만 하고 판단을 다시 하지 않는다.
 * 누락은 저장된 {@code missed_at}만 본다 (T13).
 */
public interface ContactQuery {

    Optional<ContactPanelResponse.Guardian> guardian(long guardianId);

    /** 무지개다리 아닌 아이의 진행 중(OPEN) 예정 중 이번 주 일요일까지거나 누락인 것. 연락 대상 목록(#152)과 같은 범위 */
    List<PanelItem> panelItems(long guardianId, LocalDate weekEnd);

    /** 오늘(한국 시간) 이 보호자에게 남긴 마지막 연락 (POL-CNT-006) */
    Optional<ContactPanelResponse.TodayContact> todayContact(long guardianId, LocalDate today);

    long countHistory(long guardianId);

    /** 최근 순 */
    List<HistoryRow> history(long guardianId, int limit, long offset);

    /** 한 아이의 연락 기록 전부, 최근 순 (아이 상세 통합 타임라인, FR-VIS-003). 행마다 어떤 예정 항목에 남긴 것인지 붙는다 */
    List<HistoryRow> petHistory(long petId);

    /** 진행 중(OPEN)인 예정만 돌려준다. 없거나 끝난 예정은 빠진다 */
    List<OpenSchedule> openSchedules(Collection<Long> scheduleIds);

    /** 아직 열린(OPEN) 주기 id를 잠가 읽는다 (FOR UPDATE). 예약을 함께 잡는 연락 저장이 잠금 뒤 다시 확인할 때 */
    List<Long> lockOpenScheduleIds(Collection<Long> scheduleIds);

    /** 아이 행을 id 순서로 잠근다 (FOR UPDATE, 쓰지 않음). 예약 없는 연락 저장이 주기보다 먼저 잡는다 (아이 → 주기, #638) */
    void lockPets(Collection<Long> petIds);

    /**
     * 같은 집 일괄 적용 범위({@link #householdSchedules}와 같은 조건)에 진행 중 주기가 있는 이 보호자의 아이 id (잠그지 않음).
     * 일괄 적용이 이 아이들만 먼저 잠근다: 넣을 주기가 없는 형제까지 기다리지 않게 (#657, PR #648 리뷰)
     */
    List<Long> householdPetIds(long guardianId, LocalDate weekEnd);

    /**
     * 노쇼 → 다음 날 연락 대상 (#436, POL-RSV-010): 그 아이 · 서비스의 열린(OPEN) 주기 id.
     * 접종이면 vaccineTypeIds에 든 종류만 (예약한 종류). 미용이면 vaccineTypeIds는 비어 있다
     */
    List<Long> openScheduleIdsOf(long petId, ServiceType serviceType, Collection<Long> vaccineTypeIds);

    /** 예약 취소 → 되돌릴 주기 (#634): {@link #openScheduleIdsOf}와 같고, 연락 상태가 '예약함'(BOOKED)인 것만 */
    List<Long> bookedOpenScheduleIdsOf(long petId, ServiceType serviceType, Collection<Long> vaccineTypeIds);

    /**
     * 한 번 저장한 연락 결과 행들과 그 주기 · 아이 · 보호자 값 (후속 처리 C14). 결과가 있는 행만 읽는다: 문자로 남긴 결과는 들어가고, 2일차 자동 문자처럼 결과 없는 모의 발송 행은 빠진다 (#240).
     * 그 주기(schedule) 행을 트랜잭션 끝까지 잠근다: 같은 항목에 동시에 온 저장이 횟수를 덮어쓰거나 2일차 문자를 두 번 남기지 않게
     */
    List<GroupItem> groupItems(String contactGroupId);

    /** 그 방문이 완료시킨 주기와 방문일 (전환 판정 C14, DB 설계 5-3). 그 방문으로 완료된 주기가 없으면 빈 값 */
    Optional<CompletedSchedule> completedBy(long visitId);

    /** 그 주기에 남긴 연락들 (모의 발송 행 포함, 전환 판정 C14) */
    List<ConversionRule.Contact> contactsOf(long scheduleId);

    /** @param missThresholdDays 주기를 만들 때 복사한 누락 기준 (POL-MISS-001 · 005) */
    record CompletedSchedule(long scheduleId, LocalDate dueDate, int missThresholdDays, LocalDate visitDate) {
    }

    /** 지금 쓰는 문자 문구 (message_template, 정책 4-3, FR-ADM-008). code = VACCINE · GROOMING */
    String messageTemplate(String templateCode);

    /**
     * @param noAnswerCount   저장 전 그 주기의 연속 '전화 안 받음' 횟수 (schedule)
     * @param prevContactState · prevNextContactDate 저장 전 그 주기의 연락 상태 · 다음 연락 예정일 (schedule)
     * @param vaccineTypeName 접종이면 접종 종류 이름, 미용이면 null
     * @param majorVaccine    주요 접종(vaccine_type.is_major)인지. 2일차 문자 문구 고르기에 쓴다 (#174)
     */
    record GroupItem(long scheduleId, long petId, String petName, long guardianId, String phone, boolean smsAgreed,
                     String result, LocalDate nextContactDate, int noAnswerCount, ContactState prevContactState,
                     LocalDate prevNextContactDate, ServiceType serviceType,
                     String vaccineTypeName, boolean majorVaccine, LocalDate dueDate, LocalDateTime contactedAt,
                     long createdBy) {
    }

    record PanelItem(long petId, String petName, ContactPanelResponse.Item item) {
    }

    /**
     * @param itemName        그 연락을 남긴 예정 항목: 접종이면 접종 종류 이름, 미용이면 '미용'
     * @param nextContactDate 그 행에 남긴 다음 연락 예정일 ('전화 안 받음' 행만). 기록 수정 창이 처음 값으로 쓴다 (#178)
     */
    record HistoryRow(long id, LocalDateTime contactedAt, String method, String result, String talkedWith, String memo,
                      String staffName, long createdBy, boolean edited, boolean converted, boolean mockSms,
                      String petName, String itemName, LocalDate nextContactDate) {

        /** 다음 연락 예정일 없이 (#178 전 모양) */
        public HistoryRow(long id, LocalDateTime contactedAt, String method, String result, String talkedWith,
                          String memo, String staffName, long createdBy, boolean edited, boolean converted,
                          boolean mockSms, String petName, String itemName) {
            this(id, contactedAt, method, result, talkedWith, memo, staffName, createdBy, edited, converted, mockSms,
                    petName, itemName, null);
        }
    }

    /** serviceType · vaccineTypeId는 '예약함'에서 예약을 잡을 때 쓴다 (#434) */
    record OpenSchedule(long scheduleId, long petId, long guardianId, boolean petActive, ServiceType serviceType,
                        Long vaccineTypeId) {

        public OpenSchedule(long scheduleId, long petId, long guardianId, boolean petActive) {
            this(scheduleId, petId, guardianId, petActive, null, null);
        }
    }

    /**
     * 같은 집 일괄 적용(FR-CNT-006, #179)에 쓸 이 보호자 아이들의 진행 중(OPEN) 예정. 아이 상태와 저장된 보류 마감을 함께 준다.
     * 범위는 예정일이 이번 주 일요일({@code weekEnd})까지이거나 누락 판정된 주기만이다 (정책 담당 결정, API 설계 3-6 · 7장 19번, PR #312).
     * 다른 저장과 겹쳐도 안 받은 횟수를 최신 값으로 보도록 행을 잠근다 (PR #310 리뷰).
     * 무지개다리 · 보류 아이를 빼는 판단은 {@code HouseholdRule}이 한다.
     * {@code petIds}(먼저 잠근 아이) 밖의 주기는 잠그지도 돌려주지도 않는다: 아이 → 주기 잠금 순서를 지키려고 (#657)
     */
    List<HouseholdRule.Schedule> householdSchedules(long guardianId, LocalDate weekEnd, Collection<Long> petIds);

    /** 진행 중(OPEN)인 예정만 문자 문구 값과 함께 돌려준다 ([문자 보내기], #174). 없거나 끝난 예정은 빠진다 */
    List<SmsTarget> smsTargets(Collection<Long> scheduleIds);

    /**
     * 문자 한 통을 채우고 기록할 값 (모의 발송, {@code MockSmsWriter}). vaccineTypeName은 미용이면 null,
     * majorVaccine은 주요 접종(vaccine_type.is_major)인지
     */
    record SmsTarget(long scheduleId, long petId, String petName, long guardianId, String phone, boolean smsAgreed,
                     boolean petActive, ServiceType serviceType, String vaccineTypeName, boolean majorVaccine,
                     LocalDate dueDate) {
    }
}
