package com.dadayiksun.crm.view;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

import org.springframework.stereotype.Component;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.contact.domain.ContactResult;
import com.dadayiksun.crm.customer.domain.PetStatus;
import com.dadayiksun.crm.customer.dto.PetDetail;
import com.dadayiksun.crm.customer.service.PetDetailReader;
import com.dadayiksun.crm.report.domain.ReportTemplate;
import com.dadayiksun.crm.report.service.ReportTemplateReader;
import com.dadayiksun.crm.view.TimelineLine.Kind;

/**
 * 계약 C19 아이 일정 요약 리포트 조립 (S-10, API 설계 3-9, FR-RPT-001, POL-RPT-001~003).
 * customer(아이 · 보호자) + cycle(진행 중 주기, C4 Reader) + visit · contact(타임라인 C9 Reader) + report(양식) + 병원 정보(C2)를 합친다.
 * 업무 패키지는 view를 import하지 못하므로 조립은 여기서 한다 (API 설계 4-1, K13). 판단은 다시 하지 않는다:
 * 누락은 cycle이 저장한 값 그대로, 연락 요약은 contact가 만든 줄 그대로 쓴다 (K12 · K17 ②).
 * 진료 내용이 들어갈 수 있는 메모는 담지 않는다 (POL-RPT-002). 양식에서 끈 항목은 null이다.
 */
@Component
public class ReportAssembler {

    // A4 한 장을 넘지 않게 최근 줄만 남긴다. 관리자가 바꾸지 않는 고정값이라 양식(report_template)에 두지 않는다 (POL-RPT-003, C1, #277)
    static final int HISTORY_MAX_LINES = 12;
    static final int CONTACT_MAX_LINES = 5;
    // 보호자에게 의미 없는 내부 결과 낱말. 줄 끝 칸(결과)이 이것이면 낱말만 떼고 줄은 남긴다 (#540 안 A). '모의 발송'은 contact 요약 줄의 낱말 그대로
    static final List<String> HIDDEN_RESULTS = List.of(ContactResult.NO_ANSWER.label(), "모의 발송");

    private final PetDetailReader customer;
    private final PetScheduleReader schedules;
    private final VisitTimelineReader visits;
    private final ContactTimelineReader contacts;
    private final ReportTemplateReader templates;
    private final SettingService settings;
    private final KstClock clock;

    public ReportAssembler(PetDetailReader customer, PetScheduleReader schedules, VisitTimelineReader visits,
            ContactTimelineReader contacts, ReportTemplateReader templates, SettingService settings, KstClock clock) {
        this.customer = customer;
        this.schedules = schedules;
        this.visits = visits;
        this.contacts = contacts;
        this.templates = templates;
        this.settings = settings;
        this.clock = clock;
    }

    /** 없는 아이면 404 NOT_FOUND (customer가 던진다). 무지개다리 아이는 만들지 않는다: 409 PET_RAINBOW_REPORT (POL-END-002, #277) */
    public Response assemble(long petId) {
        PetDetail detail = customer.read(petId);
        if (PetStatus.valueOf(detail.pet().status()) == PetStatus.RAINBOW) {
            throw new ApiException(ErrorCode.PET_RAINBOW_REPORT);
        }
        ReportTemplate t = templates.read();
        PetDetail.PetBlock pet = detail.pet();

        PetInfo petInfo = !t.showPetInfo() ? null
                : new PetInfo(pet.name(), pet.breed().name(), pet.birthDate(), pet.birthDateEstimated(),
                        pet.coatType().name(), pet.groomInterval() == null ? null : pet.groomInterval().days());
        List<NextSchedule> next = !t.showNextDue() ? null
                : schedules.openSchedules(petId).stream()
                        .map(s -> new NextSchedule(s.serviceType(),
                                s.vaccineType() == null ? null : s.vaccineType().name(), s.dueDate(), s.missed()))
                        .toList();
        List<HistoryLine> history = !t.showHistory() ? null : history(petId, t.historyMonths());
        List<ContactLine> contactSummary = !t.showGuidance() ? null
                : contacts.lines(petId).stream()
                        .sorted(RECENT_FIRST)
                        .limit(CONTACT_MAX_LINES)
                        .map(l -> new ContactLine(l.date(), forGuardian(l.summary())))
                        .toList();

        return new Response(t.titleFor(pet.name()),
                new Hospital(settings.getString(SettingKey.HOSPITAL_NAME), settings.getString(SettingKey.HOSPITAL_PHONE)),
                detail.guardian().name(), clock.today(),
                new Sections(petInfo, next, history, contactSummary), t.footerText(), t.careNote());
    }

    /** 지난 접종 · 미용: 양식의 기간 안(오늘 포함, 한국 시간)에서 최근 순 (API 설계 3-9). 기간이 null이면 전체 */
    private List<HistoryLine> history(long petId, Integer months) {
        LocalDate from = months == null ? null : clock.today().minusMonths(months);
        return visits.lines(petId, EnumSet.of(Kind.VACCINE, Kind.GROOMING)).stream()
                .filter(l -> from == null || !l.date().isBefore(from))
                .sorted(RECENT_FIRST)
                .limit(HISTORY_MAX_LINES)
                .map(l -> new HistoryLine(l.date(), l.kind().name(), l.summary()))
                .toList();
    }

    private static final Comparator<TimelineLine> RECENT_FIRST = Comparator
            .comparing(TimelineLine::date, Comparator.reverseOrder())
            .thenComparing(TimelineLine::id, Comparator.reverseOrder());

    /** API 설계 3-9 모양. guardianName · issuedOn · petInfo의 털 유형 · 개인 미용 주기는 화면 설계 SCR-S10-02 항목이라 더했다. careNote는 병원 공통 진료 · 상담 · 홈케어 안내 (#413). */
    public record Response(String title, Hospital hospital, String guardianName, LocalDate issuedOn,
            Sections sections, String footerNote, String careNote) {
    }

    public record Hospital(String name, String phone) {
    }

    public record Sections(PetInfo petInfo, List<NextSchedule> nextSchedules, List<HistoryLine> history,
            List<ContactLine> contactSummary) {
    }

    public record PetInfo(String name, String breedName, LocalDate birthDate, boolean birthDateEstimated,
            String coatTypeName, Integer groomIntervalDays) {
    }

    /** missed는 cycle이 저장한 누락 판정 (T13) */
    public record NextSchedule(String serviceType, String vaccineTypeName, LocalDate dueDate, boolean missed) {
    }

    /** serviceType은 VACCINE · GROOMING, summary는 접종 종류 이름 또는 '미용'. 메모는 담지 않는다 (POL-RPT-002) */
    public record HistoryLine(LocalDate date, String serviceType, String summary) {
    }

    /** "종합백신 · 전화 · 본인 · 전화 안 받음" → "종합백신 · 전화 · 본인" (#540). 결과는 contact가 만든 줄의 끝 칸이다 */
    static String forGuardian(String summary) {
        for (String hidden : HIDDEN_RESULTS) {
            if (summary.endsWith(" · " + hidden)) {
                return summary.substring(0, summary.length() - hidden.length() - 3);
            }
        }
        return summary;
    }

    /** summary는 contact가 만든 줄에서 내부 결과 낱말만 뗀 것 ({@link #forGuardian}). 메모는 담지 않는다 */
    public record ContactLine(LocalDate date, String summary) {
    }
}
