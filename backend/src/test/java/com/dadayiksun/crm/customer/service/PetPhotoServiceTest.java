package com.dadayiksun.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.customer.domain.BirthDate;
import com.dadayiksun.crm.customer.domain.Pet;
import com.dadayiksun.crm.customer.repository.PetRepository;

/** 아이 사진 올리기 · 내려 주기 (#169, FR-CUS-004, POL-REG-007, K11). 파일은 임시 폴더에 쓴다. */
class PetPhotoServiceTest {

    @TempDir
    Path dir;

    private final Map<Long, Pet> pets = new HashMap<>();
    private PetPhotoService service;

    @BeforeEach
    void setUp() {
        PetRepository repo = mock(PetRepository.class);
        when(repo.existsById(anyLong())).thenAnswer(i -> pets.containsKey(i.<Long>getArgument(0)));
        when(repo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(pets.get(i.<Long>getArgument(0))));
        when(repo.findLockedById(anyLong())).thenAnswer(i -> Optional.ofNullable(pets.get(i.<Long>getArgument(0))));
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(i -> i.<TransactionCallback<Object>>getArgument(0).doInTransaction(null));
        org.mockito.Mockito.doAnswer(i -> {
            i.<java.util.function.Consumer<org.springframework.transaction.TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        service = new PetPhotoService(repo, tx, dir.resolve("photos").toString(), DataSize.ofKilobytes(100));
        Pet p = Pet.register(7L, "보리", "DOG", null, 1L, 3L, new BirthDate(LocalDate.of(2023, 5, 2), false));
        ReflectionTestUtils.setField(p, "petId", 12L);
        pets.put(12L, p);
    }

    private static byte[] image(String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) {
        return new MockMultipartFile("file", name, type, bytes);
    }

    private static Consumer<ApiException> code(ErrorCode code) {
        return e -> assertThat(e.code()).isEqualTo(code);
    }

    private Path photos() {
        return dir.resolve("photos");
    }

    @Test
    void PNG를_올리면_서버가_새_이름으로_저장하고_경로만_DB에_둔다() throws IOException {
        String url = service.upload(12L, file("../../evil name.PNG", "image/png", image("png")));

        String stored = pets.get(12L).getPhotoUrl();
        assertThat(stored).matches("12-[0-9a-f-]{36}\\.png");
        assertThat(url).isEqualTo("/api/pets/12/photo?v=" + stored);
        assertThat(Files.readAllBytes(photos().resolve(stored))).isEqualTo(image("png"));
        try (var files = Files.list(photos())) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void JPEG도_받고_다시_올리면_옛_파일을_지운다() throws IOException {
        service.upload(12L, file("a.png", "image/png", image("png")));
        String first = pets.get(12L).getPhotoUrl();

        service.upload(12L, file("b.jpeg", "image/jpeg", image("jpg")));

        String second = pets.get(12L).getPhotoUrl();
        assertThat(second).endsWith(".jpg");
        assertThat(Files.exists(photos().resolve(first))).isFalse();
        assertThat(Files.exists(photos().resolve(second))).isTrue();
        assertThat(service.read(12L).contentType()).isEqualTo("image/jpeg");
    }

    @Test
    void 사진만_지우면_DB_칸과_파일이_비고_다시_지워도_그대로다() throws IOException {
        service.upload(12L, file("a.png", "image/png", image("png")));
        String stored = pets.get(12L).getPhotoUrl();

        service.delete(12L);

        assertThat(pets.get(12L).getPhotoUrl()).isNull();
        assertThat(Files.exists(photos().resolve(stored))).isFalse();
        service.delete(12L);
        assertThat(pets.get(12L).getPhotoUrl()).isNull();
        assertThatThrownBy(() -> service.delete(99L)).isInstanceOfSatisfying(ApiException.class, code(ErrorCode.NOT_FOUND));
    }

    @Test
    void 파일을_못_지우면_예외로_DB_이름을_남겨_다시_지울_수_있다() throws IOException {
        service.upload(12L, file("a.png", "image/png", image("png")));
        String stored = pets.get(12L).getPhotoUrl();
        // 같은 이름의 비지 않은 폴더로 바꿔 deleteIfExists가 실패하게 한다
        Files.delete(photos().resolve(stored));
        Files.createDirectories(photos().resolve(stored).resolve("x"));

        assertThatThrownBy(() -> service.delete(12L)).isInstanceOf(java.io.UncheckedIOException.class);
        assertThat(pets.get(12L).getPhotoUrl()).isEqualTo(stored);
    }

    @Test
    void 파일이_없거나_비면_사진을_입력해_달라고_한다() {
        assertThatThrownBy(() -> service.upload(12L, null)).hasMessage("사진을(를) 입력해 주세요.");
        assertThatThrownBy(() -> service.upload(12L, file("a.png", "image/png", new byte[0])))
                .hasMessage("사진을(를) 입력해 주세요.");
    }

    @Test
    void 허용하지_않는_확장자_형식_불일치_위장_파일_깨진_이미지는_400이고_저장하지_않는다() throws IOException {
        byte[] png = image("png");
        byte[] fakePng = new byte[64];
        System.arraycopy(png, 0, fakePng, 0, 8); // PNG 앞 8바이트만 맞고 나머지는 이미지가 아님
        var cases = new MockMultipartFile[] {
            file("a.gif", "image/gif", png),
            file("a.svg", "image/svg+xml", "<svg onload=alert(1)/>".getBytes(StandardCharsets.UTF_8)),
            file("noext", "image/png", png),
            file("a.png", "text/html", png),
            file("a.png", "image/png", "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8)),
            file("a.jpg", "image/jpeg", png), // 확장자는 JPEG인데 내용은 PNG
            file("a.png", "image/png", fakePng),
        };
        for (MockMultipartFile f : cases) {
            assertThatThrownBy(() -> service.upload(12L, f)).as(f.getOriginalFilename() + " " + f.getContentType())
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                        assertThat(e.fields()).extracting("field").containsExactly("file");
                    });
        }
        assertThat(pets.get(12L).getPhotoUrl()).isNull();
        assertThat(Files.exists(photos())).isFalse();
    }

    @Test
    void 크기_상한을_넘으면_400() {
        byte[] big = new byte[100 * 1024 + 1];
        assertThatThrownBy(() -> service.upload(12L, file("a.png", "image/png", big)))
                .isInstanceOfSatisfying(ApiException.class, code(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 없는_아이는_404이고_파일도_보지_않는다() {
        assertThatThrownBy(() -> service.upload(99L, null)).isInstanceOfSatisfying(ApiException.class,
                code(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.read(99L)).isInstanceOfSatisfying(ApiException.class,
                code(ErrorCode.NOT_FOUND));
    }

    @Test
    void 사진이_없거나_파일이_사라졌거나_저장_폴더_밖을_가리키면_404() throws IOException {
        assertThatThrownBy(() -> service.read(12L)).isInstanceOfSatisfying(ApiException.class,
                code(ErrorCode.NOT_FOUND));

        pets.get(12L).changePhoto("12-gone.png");
        assertThatThrownBy(() -> service.read(12L)).isInstanceOf(ApiException.class);

        Files.writeString(dir.resolve("secret.png"), "x");
        pets.get(12L).changePhoto("../secret.png");
        assertThatThrownBy(() -> service.read(12L)).isInstanceOfSatisfying(ApiException.class,
                code(ErrorCode.NOT_FOUND));
    }

    @Test
    void DB_저장이_실패하면_새로_쓴_파일을_지운다() throws IOException {
        PetRepository repo = mock(PetRepository.class);
        when(repo.existsById(12L)).thenReturn(true);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenThrow(new IllegalStateException("db down"));
        PetPhotoService failing = new PetPhotoService(repo, tx, photos().toString(), DataSize.ofKilobytes(100));

        assertThatThrownBy(() -> failing.upload(12L, file("a.png", "image/png", image("png"))))
                .isInstanceOf(IllegalStateException.class);
        try (var files = Files.list(photos())) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    void 올린_사진을_그대로_내려_준다() throws IOException {
        service.upload(12L, file("a.png", "image/png", image("png")));

        PetPhotoService.Photo photo = service.read(12L);

        assertThat(photo.contentType()).isEqualTo("image/png");
        assertThat(photo.bytes()).isEqualTo(image("png"));
    }

    /** JPEG 머리(SOI) 바로 뒤에 EXIF(APP1)를 끼운다. 방향값과 가짜 위치 글자를 담는다 (빅 엔디안). */
    private static byte[] withExif(byte[] jpeg, int orientation) {
        byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0,
                0, 0, 0, 0, 'G', 'P', 'S', 'X'};
        int len = 2 + 6 + tiff.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE1, (byte) (len >> 8), (byte) len, 'E', 'x', 'i', 'f', 0, 0});
        out.writeBytes(tiff);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static byte[] sized(int w, int h) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_BYTE_BINARY), "png", out);
        return out.toByteArray();
    }

    @Test
    void 한_변이_8000px을_넘으면_400이고_8000px까지는_받는다() throws IOException {
        assertThatThrownBy(() -> service.upload(12L, file("big.png", "image/png", sized(8001, 1))))
                .isInstanceOfSatisfying(ApiException.class, code(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.upload(12L, file("big.png", "image/png", sized(1, 8001))))
                .isInstanceOfSatisfying(ApiException.class, code(ErrorCode.VALIDATION_FAILED));
        assertThat(pets.get(12L).getPhotoUrl()).isNull();

        service.upload(12L, file("ok.png", "image/png", sized(8000, 1)));
        assertThat(pets.get(12L).getPhotoUrl()).isNotNull();
    }

    @Test
    void 저장한_JPEG에는_EXIF가_없고_방향값은_픽셀에_반영된다() throws IOException {
        byte[] upload = withExif(image("jpg"), 6);
        assertThat(PetPhotoService.jpegOrientation(upload)).isEqualTo(6);

        service.upload(12L, file("a.jpg", "image/jpeg", upload));

        byte[] stored = Files.readAllBytes(photos().resolve(pets.get(12L).getPhotoUrl()));
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("Exif").doesNotContain("GPSX");
        assertThat(PetPhotoService.jpegOrientation(stored)).isEqualTo(1);
        BufferedImage img = ImageIO.read(new java.io.ByteArrayInputStream(stored));
        assertThat(img.getWidth()).isEqualTo(3); // 4×3을 시계 방향 90도로 돌렸다
        assertThat(img.getHeight()).isEqualTo(4);
    }

    @Test
    void 방향값_1부터_8까지_왼쪽_위_점이_제자리로_간다() {
        int red = 0xFF0000;
        BufferedImage src = new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB);
        src.setRGB(0, 0, red); // 저장된 픽셀의 왼쪽 위
        // 방향값마다 보이는 그림에서 그 점이 가야 할 곳 (EXIF 2.32 방향 정의)
        int[][] expected = {{0, 0}, {0, 0}, {3, 0}, {3, 2}, {0, 2}, {0, 0}, {2, 0}, {2, 3}, {0, 3}};
        for (int o = 1; o <= 8; o++) {
            BufferedImage out = PetPhotoService.orient(src, o);
            assertThat(out.getWidth()).as("방향 %d 가로", o).isEqualTo(o >= 5 ? 3 : 4);
            assertThat(out.getRGB(expected[o][0], expected[o][1]) & 0xFFFFFF).as("방향 %d", o).isEqualTo(red);
        }
    }

    @Test
    void EXIF_오프셋이_넘치거나_APP1_밖을_가리키면_방향값은_1() throws IOException {
        byte[] bad = withExif(image("jpg"), 6);
        // TIFF 머리 뒤 IFD 오프셋(빅 엔디안 4바이트)을 아주 큰 값으로 바꾼다
        int at = 2 + 4 + 6 + 4;
        bad[at] = 0x7F;
        bad[at + 1] = (byte) 0xFF;
        bad[at + 2] = (byte) 0xFF;
        bad[at + 3] = (byte) 0xF3;
        assertThat(PetPhotoService.jpegOrientation(bad)).isEqualTo(1);
    }

    @Test
    void 저장한_PNG에는_글_조각_tEXt가_없다() throws IOException {
        byte[] png = image("png");
        // IHDR(8 + 25바이트) 바로 뒤에 tEXt 조각을 끼운다. CRC는 ImageIO가 보지 않아 0으로 둔다
        byte[] text = "tEXtGPSX secret".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(png, 0, 33);
        out.writeBytes(new byte[] {0, 0, 0, (byte) (text.length - 4)});
        out.writeBytes(text);
        out.writeBytes(new byte[4]);
        out.write(png, 33, png.length - 33);

        service.upload(12L, file("a.png", "image/png", out.toByteArray()));

        byte[] stored = Files.readAllBytes(photos().resolve(pets.get(12L).getPhotoUrl()));
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("tEXt").doesNotContain("secret");
    }

    @Test
    void 사진이_안_올라가는_이유마다_다른_안내를_준다() throws IOException {
        // 정책 4-2 '사진 형식 오류 · 용량 초과 · 크기 초과 · 파일을 읽지 못함' (#405). 모두 400 VALIDATION_FAILED, 칸은 file
        assertThatThrownBy(() -> service.upload(12L, file("a.heic", "image/heic", image("png"))))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo(PetPhotoService.FORMAT_MESSAGE));
        assertThatThrownBy(() -> service.upload(12L, file("a.png", "image/png", "not an image".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo(PetPhotoService.FORMAT_MESSAGE));
        assertThatThrownBy(() -> service.upload(12L, file("big.png", "image/png", new byte[101 * 1024])))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo(PetPhotoService.SIZE_MESSAGE));
        assertThatThrownBy(() -> service.upload(12L, file("wide.png", "image/png", sized(8001, 1))))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo(PetPhotoService.PIXEL_MESSAGE));
        byte[] png = image("png");
        byte[] cut = java.util.Arrays.copyOf(png, 20); // PNG 머리 조각만 남은 깨진 파일
        assertThatThrownBy(() -> service.upload(12L, file("cut.png", "image/png", cut)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo(PetPhotoService.UNREADABLE_MESSAGE));
        assertThat(pets.get(12L).getPhotoUrl()).isNull();
    }
}
