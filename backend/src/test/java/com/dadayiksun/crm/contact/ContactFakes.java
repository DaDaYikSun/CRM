package com.dadayiksun.crm.contact;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.domain.HouseholdRule;
import com.dadayiksun.crm.contact.dto.ContactPanelResponse;
import com.dadayiksun.crm.contact.repository.ContactLogRepository;
import com.dadayiksun.crm.contact.repository.ContactQuery;
import com.dadayiksun.crm.contact.service.ContactFollowUpService;

/** 연락 서비스 테스트용 메모리 저장소. 값은 테스트가 채운다. */
public final class ContactFakes {

    private ContactFakes() {
    }

    /** 2026-11-25(수) 10시, 한국 시간 */
    public static KstClock clock() {
        return new KstClock(Clock.fixed(
                ZonedDateTime.of(2026, 11, 25, 10, 0, 0, 0, KstClock.ZONE).toInstant(), KstClock.ZONE));
    }

    public static class Query implements ContactQuery {
        /** 노쇼 리스너가 찾을 열린 주기 id (#436) */
        public final List<Long> noShowSchedules = new ArrayList<>();
        /** 마지막으로 물은 접종 종류 (노쇼 뒤 종류마다 올리는지 보려고) */
        public final List<Long> askedNoShowTypes = new ArrayList<>();
        /** 예약 없는 연락 저장이 잠근 아이 id (#638) */
        public final List<Collection<Long>> lockedPets = new ArrayList<>();

        @Override
        public void lockPets(Collection<Long> petIds) {
            lockedPets.add(List.copyOf(petIds));
        }

        /** 일괄 적용 범위에 주기가 있는 아이 id. 비어 있으면 household에 든 아이로 (#657) */
        public final List<Long> householdPets = new ArrayList<>();

        @Override
        public List<Long> householdPetIds(long guardianId, java.time.LocalDate weekEnd) {
            return householdPets.isEmpty()
                    ? household.stream().map(HouseholdRule.Schedule::petId).distinct().sorted().toList()
                    : householdPets;
        }

        @Override
        public List<Long> openScheduleIdsOf(long petId, com.dadayiksun.crm.visit.domain.ServiceType serviceType, Collection<Long> vaccineTypeIds) {
            askedNoShowTypes.clear();
            askedNoShowTypes.addAll(vaccineTypeIds);
            return noShowSchedules;
        }

        /** 취소 리스너가 찾을 '예약함' 열린 주기 id (#634) */
        public final List<Long> bookedSchedules = new ArrayList<>();
        public final List<Long> askedCanceledTypes = new ArrayList<>();

        @Override
        public List<Long> bookedOpenScheduleIdsOf(long petId, com.dadayiksun.crm.visit.domain.ServiceType serviceType,
                Collection<Long> vaccineTypeIds) {
            askedCanceledTypes.clear();
            askedCanceledTypes.addAll(vaccineTypeIds);
            return bookedSchedules;
        }

        public ContactPanelResponse.Guardian guardian;
        public final List<PanelItem> panelItems = new ArrayList<>();
        public ContactPanelResponse.TodayContact todayContact;
        public final List<HistoryRow> history = new ArrayList<>();
        public final List<OpenSchedule> open = new ArrayList<>();
        public final List<HistoryRow> petHistory = new ArrayList<>();
        public LocalDate askedWeekEnd;

        @Override
        public Optional<ContactPanelResponse.Guardian> guardian(long guardianId) {
            return Optional.ofNullable(guardian).filter(g -> g.guardianId() == guardianId);
        }

        @Override
        public List<PanelItem> panelItems(long guardianId, LocalDate weekEnd) {
            askedWeekEnd = weekEnd;
            return panelItems;
        }

        @Override
        public Optional<ContactPanelResponse.TodayContact> todayContact(long guardianId, LocalDate today) {
            return Optional.ofNullable(todayContact);
        }

        @Override
        public long countHistory(long guardianId) {
            return history.size();
        }

        @Override
        public List<HistoryRow> history(long guardianId, int limit, long offset) {
            return history.stream().skip(offset).limit(limit).toList();
        }

        @Override
        public List<HistoryRow> petHistory(long petId) {
            return petHistory;
        }

        public final List<GroupItem> groupItems = new ArrayList<>();
        public final java.util.Map<String, String> templates = new java.util.HashMap<>();

        public final java.util.Map<Long, CompletedSchedule> completed = new java.util.HashMap<>();
        public final java.util.Map<Long, List<com.dadayiksun.crm.contact.domain.ConversionRule.Contact>> contacts =
                new java.util.HashMap<>();

        @Override
        public Optional<CompletedSchedule> completedBy(long visitId) {
            return Optional.ofNullable(completed.get(visitId));
        }

        @Override
        public List<com.dadayiksun.crm.contact.domain.ConversionRule.Contact> contactsOf(long scheduleId) {
            return contacts.getOrDefault(scheduleId, List.of());
        }

        @Override
        public List<GroupItem> groupItems(String contactGroupId) {
            return groupItems;
        }

        @Override
        public String messageTemplate(String templateCode) {
            return templates.get(templateCode);
        }

        /** 잠금 뒤 다시 봤을 때 끝나 있는 주기 (방문 저장이 먼저 끝낸 경우) */
        public final List<Long> closedAfterLock = new ArrayList<>();

        @Override
        public List<Long> lockOpenScheduleIds(Collection<Long> scheduleIds) {
            return scheduleIds.stream().filter(id -> !closedAfterLock.contains(id)).toList();
        }

        @Override
        public List<OpenSchedule> openSchedules(Collection<Long> scheduleIds) {
            return open.stream().filter(s -> scheduleIds.contains(s.scheduleId())).toList();
        }

        public final List<SmsTarget> smsTargets = new ArrayList<>();

        @Override
        public List<SmsTarget> smsTargets(Collection<Long> scheduleIds) {
            return smsTargets.stream().filter(s -> scheduleIds.contains(s.scheduleId())).toList();
        }

        /** 같은 집 아이들의 진행 중 예정 (같은 집 일괄 적용, #179) */
        public final List<HouseholdRule.Schedule> household = new ArrayList<>();

        @Override
        public List<HouseholdRule.Schedule> householdSchedules(long guardianId, java.time.LocalDate weekEnd,
                Collection<Long> petIds) {
            return household.stream().filter(s -> petIds.contains(s.petId())).toList();
        }
    }

    public static class Logs implements ContactLogRepository {
        public final List<Row> rows = new ArrayList<>();

        @Override
        public long insert(Row row) {
            rows.add(row);
            return 1000L + rows.size(); // 가짜 contact_log_id
        }

        public final List<MockSmsRow> mockSms = new ArrayList<>();
        /** {contactLogId, visitId} */
        public final List<long[]> converted = new ArrayList<>();

        /** 전환을 지운 주기 */
        public final List<Long> cleared = new ArrayList<>();

        @Override
        public void markConverted(long contactLogId, long visitId) {
            converted.add(new long[] {contactLogId, visitId});
        }

        @Override
        public void clearConverted(long scheduleId) {
            cleared.add(scheduleId);
        }

        @Override
        public void insertMockSms(MockSmsRow row) {
            mockSms.add(row);
        }
    }

    public static class FollowUp extends ContactFollowUpService {
        public final List<String> applied = new ArrayList<>();

        public FollowUp() {
            super(null, null, null, null);
        }

        @Override
        public Outcome apply(String contactGroupId) {
            applied.add(contactGroupId);
            return new Outcome(List.of(), null);
        }
    }
}
