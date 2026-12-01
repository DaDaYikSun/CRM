package com.dadayiksun.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** 배포(prod) 프로필 사진 폴더 확인 (#316, K11). 로컬 · 테스트 기본값은 그대로인지도 본다. */
class PhotoDirGuardTest {

    @TempDir
    Path tmp;

    // --- 확인 규칙 ---

    @Test
    void 값이_없거나_비면_막는다() {
        assertThatThrownBy(() -> PhotoDirGuard.check(null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PHOTO_DIR이 필요합니다");
        assertThatThrownBy(() -> PhotoDirGuard.check("  ")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PHOTO_DIR이 필요합니다");
    }

    @Test
    void 상대_경로면_막는다() {
        assertThatThrownBy(() -> PhotoDirGuard.check("./data/photos")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("절대 경로");
    }

    @Test
    void 없는_폴더면_막고_만들지_않는다() {
        Path missing = tmp.resolve("volume");
        assertThatThrownBy(() -> PhotoDirGuard.check(missing.toString())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("폴더가 없습니다");
        assertThat(missing).doesNotExist();
    }

    @Test
    void 폴더가_아니라_파일이면_막는다() throws Exception {
        Path file = Files.createFile(tmp.resolve("photos.txt"));
        assertThatThrownBy(() -> PhotoDirGuard.check(file.toString())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("폴더가 없습니다");
    }

    @Test
    void 쓸_수_없는_폴더면_막는다() throws Exception {
        // 권한으로 쓰기를 막을 수 있는 POSIX(CI 리눅스)에서만 돈다. root면 권한을 무시하므로 건너뛴다
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Path readOnly = Files.createDirectory(tmp.resolve("ro"));
        Files.setPosixFilePermissions(readOnly, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            assumeFalse(Files.isWritable(readOnly));
            assertThatThrownBy(() -> PhotoDirGuard.check(readOnly.toString()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("쓸 수 없습니다");
        } finally {
            Files.setPosixFilePermissions(readOnly, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    @Test
    void 쓸_수_있는_절대_경로_폴더면_통과하고_흔적을_남기지_않는다() throws Exception {
        Path volume = Files.createDirectory(tmp.resolve("volume"));
        assertThat(PhotoDirGuard.check(volume.toString())).isEqualTo(volume.toAbsolutePath().normalize());
        try (var files = Files.list(volume)) {
            assertThat(files).isEmpty();
        }
    }

    // --- 프로필별 시작 (application.yml · application-prod.yml을 실제로 읽는다) ---

    @Configuration(proxyBeanMethods = false)
    @Import(PhotoDirGuard.class)
    static class GuardOnly {
    }

    private ConfigurableApplicationContext start(String profile, String... args) {
        SpringApplicationBuilder b = new SpringApplicationBuilder(GuardOnly.class).web(WebApplicationType.NONE)
                .logStartupInfo(false);
        if (profile != null) {
            b.profiles(profile);
        }
        return b.run(args);
    }

    @Test
    void prod에서_PHOTO_DIR_없이_켜면_시작이_멈춘다() {
        // 빈 값을 명령줄 인자로 준다: 환경 변수 · backend/.env보다 앞서서 PC 설정과 상관없이 돈다 (PR #371 리뷰)
        assertThatThrownBy(() -> start("prod", "--PHOTO_DIR=").close()).hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause().hasMessageContaining("PHOTO_DIR이 필요합니다");
    }

    @Test
    void prod에서_없는_폴더를_주면_시작이_멈춘다() {
        String missing = tmp.resolve("not-mounted").toString();
        assertThatThrownBy(() -> start("prod", "--PHOTO_DIR=" + missing).close())
                .hasRootCauseInstanceOf(IllegalStateException.class).rootCause()
                .hasMessageContaining("폴더가 없습니다");
    }

    @Test
    void prod에서_쓸_수_있는_볼륨이면_뜬다() throws Exception {
        Path volume = Files.createDirectory(tmp.resolve("volume"));
        try (ConfigurableApplicationContext ctx = start("prod", "--PHOTO_DIR=" + volume)) {
            assertThat(ctx.getBean(PhotoDirGuard.class)).isNotNull();
            assertThat(ctx.getEnvironment().getProperty("crm.photo.dir")).isEqualTo(volume.toString());
        }
    }

    @Test
    void 기본_local_demo_프로필은_확인하지_않고_기본_폴더로_뜬다() {
        assumeTrue(System.getenv("PHOTO_DIR") == null && !dotenvHasPhotoDir(), "이 PC의 환경 변수나 backend/.env에 PHOTO_DIR이 있으면 건너뛴다");
        for (String profile : new String[] {null, "local", "demo"}) {
            try (ConfigurableApplicationContext ctx = start(profile)) {
                assertThat(ctx.getBeanNamesForType(PhotoDirGuard.class)).isEmpty();
                assertThat(ctx.getEnvironment().getProperty("crm.photo.dir")).isEqualTo("./data/photos");
            }
        }
    }

    @Test
    void 앞뒤_공백이_붙은_경로는_다듬지_않고_원문으로_본다() throws Exception {
        Path volume = Files.createDirectory(tmp.resolve("volume2"));
        // PetPhotoService는 원문 경로에 저장하므로 공백이 붙은 경로는 볼륨이 아니다 (리눅스: 폴더 없음, Windows: 올바른 경로 아님)
        assertThatThrownBy(() -> PhotoDirGuard.check(volume + " ")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'" + volume + " ");
    }

    /** 앱이 읽는 backend/.env(spring.config.import)에 PHOTO_DIR이 있는지 */
    private static boolean dotenvHasPhotoDir() {
        try {
            Path env = Path.of(".env");
            return Files.exists(env) && Files.readAllLines(env).stream().anyMatch(l -> l.strip().startsWith("PHOTO_DIR="));
        } catch (java.io.IOException e) {
            return false;
        }
    }
}
