package com.dadayiksun.crm.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.dadayiksun.crm.auth.access.AuthTestSupport;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.error.GlobalExceptionHandler;
import com.dadayiksun.crm.common.security.JsonSecurityHandlers;
import com.dadayiksun.crm.common.security.SecurityConfig;
import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.common.time.KstClock;
import com.dadayiksun.crm.customer.dto.PetDetail;
import com.dadayiksun.crm.customer.service.PetDetailReader;
import com.dadayiksun.crm.report.domain.ReportTemplate;
import com.dadayiksun.crm.report.service.ReportTemplateReader;
import com.dadayiksun.crm.view.TimelineLine.Kind;

/**
 * C19 일정 요약 리포트 (API 설계 3-9, FR-RPT-001, POL-RPT-001~003, POL-ACC-011).
 * 진짜 조립 클래스를 쓰고 주인 도메인 Reader · 양식 · 설정만 가짜로 둔다.
 */
@WebMvcTest(controllers = ReportController.class)
@Import({SecurityConfig.class, JsonSecurityHandlers.class, GlobalExceptionHandler.class, ReportAssembler.class})
class ReportControllerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    private static final String FOOTER = "진료 내용은 이 요약에 담지 않습니다. 예정일은 아이의 기록으로 계산한 날짜입니다.";
    private static final ReportTemplate DEFAULT_TEMPLATE =
            new ReportTemplate("{아이 이름}의 일정 요약", true, true, true, true, 12, FOOTER, "산책 뒤 발을 닦아 주세요");

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private PetDetailReader customer;
    @MockitoBean
    private PetScheduleReader schedules;
    @MockitoBean
    private VisitTimelineReader visits;
    @MockitoBean
    private ContactTimelineReader contacts;
    @MockitoBean
    private ReportTemplateReader templates;
    @MockitoBean
    private SettingService settings;
    @MockitoBean
    private KstClock clock;

    private static TimelineLine line(Kind kind, long id, String date, String summary) {
        return new TimelineLine(kind, id, LocalDate.parse(date), summary, "진료 메모", "데스크 직원",
                OffsetDateTime.parse(date + "T10:00:00+09:00"), false, false, null, null);
    }

    private static PetDetail pet(String status) {
        return new PetDetail(new PetDetail.PetBlock(12L, "보리", "DOG", null, status, new PetDetail.Named(1L, "말티즈"),
                new PetDetail.Named(3L, "장모"), LocalDate.of(2023, 5, 2), false, null, null, null, null, null,
                new PetDetail.GroomInterval(34, "MEDIAN")),
                new PetDetail.GuardianBlock(7L, "김보호", "0000", List.of(), "OK", LocalDate.of(2026, 1, 2), false),
                List.of());
    }

    @BeforeEach
    void setUp() {
        when(clock.today()).thenReturn(TODAY);
        when(settings.getString(SettingKey.HOSPITAL_NAME)).thenReturn("우리동물병원");
        when(settings.getString(SettingKey.HOSPITAL_PHONE)).thenReturn("0200000000");
        when(templates.read()).thenReturn(DEFAULT_TEMPLATE);
        when(customer.read(12L)).thenReturn(pet("ACTIVE"));
        when(schedules.openSchedules(12L)).thenReturn(List.of(new PetScheduleReader.ScheduleItem(101L, "VACCINE",
                new PetScheduleReader.VaccineTypeItem(1L, "종합백신", true), LocalDate.of(2026, 11, 14), true)));
        when(visits.lines(anyLong(), any())).thenAnswer(inv -> {
            Set<Kind> kinds = inv.getArgument(1);
            return List.of(line(Kind.VACCINE, 1, "2025-11-30", "종합백신"), // 기간 첫날: 들어간다
                    line(Kind.GROOMING, 2, "2025-11-29", "미용"), // 1년 넘음: 빠진다
                    line(Kind.GROOMING, 3, "2026-10-17", "미용"))
                    .stream().filter(l -> kinds.contains(l.kind())).toList();
        });
        when(contacts.lines(12L)).thenReturn(List.of(line(Kind.CONTACT, 9, "2026-11-20", "종합백신 · 전화 · 본인 · 예약함")));
    }

    @Test
    void 데스크와_관리자는_양식대로_리포트를_받는다() throws Exception {
        for (Role role : List.of(Role.ADMIN, Role.DESK)) {
            mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(role)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.title").value("보리의 일정 요약"))
                    .andExpect(jsonPath("$.data.hospital.name").value("우리동물병원"))
                    .andExpect(jsonPath("$.data.hospital.phone").value("0200000000"))
                    .andExpect(jsonPath("$.data.guardianName").value("김보호"))
                    .andExpect(jsonPath("$.data.issuedOn").value("2026-11-30"))
                    .andExpect(jsonPath("$.data.footerNote").value(FOOTER))
                    .andExpect(jsonPath("$.data.careNote").value("산책 뒤 발을 닦아 주세요"))
                    .andExpect(jsonPath("$.data.sections.petInfo.breedName").value("말티즈"))
                    .andExpect(jsonPath("$.data.sections.petInfo.coatTypeName").value("장모"))
                    .andExpect(jsonPath("$.data.sections.petInfo.groomIntervalDays").value(34))
                    .andExpect(jsonPath("$.data.sections.nextSchedules[0].vaccineTypeName").value("종합백신"))
                    .andExpect(jsonPath("$.data.sections.nextSchedules[0].missed").value(true))
                    // 최근 1년(2025-11-30 ~ 오늘)만, 최근 순
                    .andExpect(jsonPath("$.data.sections.history.length()").value(2))
                    .andExpect(jsonPath("$.data.sections.history[0].date").value("2026-10-17"))
                    .andExpect(jsonPath("$.data.sections.history[1].serviceType").value("VACCINE"))
                    .andExpect(jsonPath("$.data.sections.history[1].memo").doesNotExist())
                    .andExpect(jsonPath("$.data.sections.contactSummary[0].summary").value("종합백신 · 전화 · 본인 · 예약함"))
                    .andExpect(jsonPath("$.data.sections.contactSummary[0].memo").doesNotExist());
        }
    }

    @Test
    void 미용사는_403이고_아무것도_읽지_않는다() throws Exception {
        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.GROOMER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        verifyNoInteractions(customer, contacts, visits);
    }

    @Test
    void 없는_아이는_404() throws Exception {
        when(customer.read(99L)).thenThrow(new ApiException(ErrorCode.NOT_FOUND));

        mvc.perform(get("/api/reports/99").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void 양식에서_끈_항목은_null이고_그_Reader는_부르지_않는다() throws Exception {
        when(templates.read()).thenReturn(new ReportTemplate("{아이 이름} 요약", false, true, false, false, 12, null, null));

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("보리 요약"))
                .andExpect(jsonPath("$.data.sections.petInfo").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.sections.history").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.sections.contactSummary").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.sections.nextSchedules[0].dueDate").value("2026-11-14"))
                .andExpect(jsonPath("$.data.footerNote").value(org.hamcrest.Matchers.nullValue()));
        verifyNoInteractions(visits, contacts);
    }

    @Test
    void 기간이_null이면_전체_이력() throws Exception {
        when(templates.read()).thenReturn(new ReportTemplate("{아이 이름}의 일정 요약", true, true, true, true, null, FOOTER, null));

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(jsonPath("$.data.sections.history.length()").value(3));
    }

    @Test
    void 기록이_많으면_최근_줄만_남긴다() throws Exception {
        doReturn(IntStream.rangeClosed(1, 20)
                .mapToObj(i -> line(Kind.GROOMING, i, TODAY.minusDays(i).toString(), "미용")).toList())
                .when(visits).lines(anyLong(), any());
        when(contacts.lines(12L)).thenReturn(IntStream.rangeClosed(1, 9)
                .mapToObj(i -> line(Kind.CONTACT, i, TODAY.minusDays(i).toString(), "미용 · 문자 · 모의 발송")).toList());

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(jsonPath("$.data.sections.history.length()").value(ReportAssembler.HISTORY_MAX_LINES))
                .andExpect(jsonPath("$.data.sections.history[0].date").value("2026-11-29"))
                .andExpect(jsonPath("$.data.sections.contactSummary.length()").value(ReportAssembler.CONTACT_MAX_LINES))
                .andExpect(jsonPath("$.data.sections.contactSummary[0].date").value("2026-11-29"));
    }

    @Test
    void 병원에서_드린_안내는_전화_안_받음_모의_발송_낱말만_뺀다() throws Exception {
        // #540 안 A: 줄은 남기고 결과 낱말만 뺀다. 다른 결과는 그대로
        when(contacts.lines(12L)).thenReturn(List.of(
                line(Kind.CONTACT, 1, TODAY.minusDays(1).toString(), "종합백신 · 전화 · 전화 안 받음"),
                line(Kind.CONTACT, 2, TODAY.minusDays(2).toString(), "미용 · 문자 · 모의 발송"),
                line(Kind.CONTACT, 3, TODAY.minusDays(3).toString(), "종합백신 · 전화 · 본인 · 예약함")));

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(jsonPath("$.data.sections.contactSummary[0].summary").value("종합백신 · 전화"))
                .andExpect(jsonPath("$.data.sections.contactSummary[1].summary").value("미용 · 문자"))
                .andExpect(jsonPath("$.data.sections.contactSummary[2].summary").value("종합백신 · 전화 · 본인 · 예약함"));
    }

    @Test
    void 기록_0건이면_빈_목록() throws Exception {
        when(schedules.openSchedules(12L)).thenReturn(List.of());
        doReturn(List.of()).when(visits).lines(anyLong(), any());
        when(contacts.lines(12L)).thenReturn(List.of());

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.nextSchedules.length()").value(0))
                .andExpect(jsonPath("$.data.sections.history.length()").value(0))
                .andExpect(jsonPath("$.data.sections.contactSummary.length()").value(0));
    }

    @Test
    void 무지개다리_아이는_리포트를_만들지_않고_409() throws Exception {
        when(customer.read(12L)).thenReturn(pet("RAINBOW"));

        mvc.perform(get("/api/reports/12").session(AuthTestSupport.session(Role.DESK)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("PET_RAINBOW_REPORT"));
        verifyNoInteractions(schedules, visits, contacts);
    }
}
