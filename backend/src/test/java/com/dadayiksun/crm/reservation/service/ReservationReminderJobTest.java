package com.dadayiksun.crm.reservation.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ReservationReminderJobTest {

    @Test
    void 야간은_21시부터_다음날_8시_전() {
        assertThat(ReservationReminderJob.isNight(LocalTime.of(18, 0))).isFalse();
        assertThat(ReservationReminderJob.isNight(LocalTime.of(21, 0))).isTrue();
        assertThat(ReservationReminderJob.isNight(LocalTime.of(7, 59))).isTrue();
        assertThat(ReservationReminderJob.isNight(LocalTime.of(8, 0))).isFalse();
    }

    /** contact → reservation만 남기고 reservation → contact import 순환은 두지 않는다 (#620) */
    @Test
    void reservation은_contact를_import하지_않는다() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/dadayiksun/crm/reservation"))) {
            List<Path> offenders = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> read(p).contains("import com.dadayiksun.crm.contact."))
                    .toList();
            assertThat(offenders).isEmpty();
        }
    }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
