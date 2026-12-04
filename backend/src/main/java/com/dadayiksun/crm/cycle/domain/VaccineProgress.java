package com.dadayiksun.crm.cycle.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 아이 상세 맨 위 카드의 접종 진행 (FR-CUS-009, #443). 저장된 접종 기록과 규칙 행으로 센다.
 *
 * <p>기초접종(PRIMARY 단계의 횟수 행)이 남았으면 '기초 {primaryTotal}회 중 {primaryDone}회', 다 채웠거나
 * 기초 행이 없으면 둘 다 null이고 화면은 '올해 {thisYear}회'를 보인다.
 * 다 채웠는지는 {@link VaccineDueDateCalculator}와 같은 규칙으로 본다: 횟수를 다 채웠거나, 지금 채우는 행의
 * 예외 나이({@code complete_from_age_days}, 종합백신 생후 16주) 이후 기록이 있으면 끝 (K24, #266).
 *
 * @param primaryTotal 기초 횟수 합. 기초가 끝났거나 없으면 null
 * @param primaryDone  맞은 기초 횟수. 기초가 끝났거나 없으면 null
 * @param thisYear     올해(한국 날짜) 이 종류를 맞은 횟수
 */
public record VaccineProgress(Integer primaryTotal, Integer primaryDone, int thisYear) {

    public static VaccineProgress of(LocalDate birthDate, List<VaccineRule> rules, List<LocalDate> doseDates, int year) {
        List<LocalDate> doses = doseDates == null ? List.of() : doseDates.stream().sorted().toList();
        int thisYear = (int) doses.stream().filter(d -> d.getYear() == year).count();
        List<VaccineRule> primary = rules == null ? List.of() : rules.stream()
                .filter(r -> r.phase() == VaccinePhase.PRIMARY && r.hasDoseCount())
                .sorted((a, b) -> Integer.compare(a.ageFromDays(), b.ageFromDays()))
                .toList();
        int total = primary.stream().mapToInt(VaccineRule::doseCount).sum();
        if (total == 0 || doses.size() >= total) {
            return new VaccineProgress(null, null, thisYear);
        }
        if (birthDate != null && !doses.isEmpty()) {
            long ageAtLast = ChronoUnit.DAYS.between(birthDate, doses.get(doses.size() - 1));
            // 지금 채우는 기초 행: 앞 행들의 횟수를 빼고 남는 행
            int remaining = doses.size();
            for (VaccineRule row : primary) {
                if (remaining < row.doseCount()) {
                    if (row.completesAt(ageAtLast)) {
                        return new VaccineProgress(null, null, thisYear);
                    }
                    break;
                }
                remaining -= row.doseCount();
            }
        }
        return new VaccineProgress(total, doses.size(), thisYear);
    }
}
