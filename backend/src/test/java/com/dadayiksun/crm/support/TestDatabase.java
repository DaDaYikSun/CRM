package com.dadayiksun.crm.support;

import java.net.URI;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 실제 MySQL 8.0이 붙는 통합 테스트의 DB 연결 (#234, NFR-DATA-002). 둘 중 하나를 쓴다.
 *
 * <ol>
 *   <li>환경 변수 {@code TEST_DB_URL}이 있으면 그 DB (각자 PC의 로컬 MySQL). 스키마 이름이 {@code _test}로 끝나야 한다.
 *       테스트가 행을 넣으므로 개발용 {@code vet_crm}을 실수로 가리키지 않게 막는다</li>
 *   <li>없으면 Testcontainers로 {@code mysql:8.0} 컨테이너를 띄운다 (도커 필요). 테스트가 끝나면 컨테이너는 지워진다</li>
 * </ol>
 *
 * 둘 다 없으면 {@link #available()}이 false라 테스트는 건너뛴다. 도커 없는 PC에서도 {@code ./gradlew test}가 깨지지 않는다.
 * 스키마는 앱과 같이 Flyway가 V1부터 마지막 파일까지 넣는다. 실행 방법은 backend/README.md '실제 DB 통합 테스트'.
 */
public final class TestDatabase {

    static final String URL_ENV = "TEST_DB_URL";
    static final String USERNAME_ENV = "TEST_DB_USERNAME";
    static final String PASSWORD_ENV = "TEST_DB_PASSWORD";

    private static MySQLContainer<?> container;

    private TestDatabase() {
    }

    /** {@code @EnabledIf("com.dadayiksun.crm.support.TestDatabase#available")}로 쓴다 */
    public static boolean available() {
        return localUrl() != null || DockerClientFactory.instance().isDockerAvailable();
    }

    /** {@code @DynamicPropertySource}에서 부른다. application.yml · .env의 DB 값보다 앞선다 */
    public static void register(DynamicPropertyRegistry registry) {
        String local = localUrl();
        if (local != null) {
            requireTestSchema(local);
            registry.add("spring.datasource.url", () -> local);
            registry.add("spring.datasource.username", () -> env(USERNAME_ENV, "root"));
            registry.add("spring.datasource.password", () -> env(PASSWORD_ENV, ""));
            return;
        }
        MySQLContainer<?> mysql = container();
        // 앱 설정(application.yml)과 같은 연결 옵션. 세션 시간대 +09:00은 hikari connection-init-sql이 그대로 맞춘다
        registry.add("spring.datasource.url",
                () -> withParams(mysql.getJdbcUrl(), "characterEncoding=UTF-8&serverTimezone=Asia/Seoul"));
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    /** 테스트 클래스 여러 개가 컨테이너 하나를 같이 쓴다 (Spring 테스트 컨텍스트 캐시와 같은 수명) */
    private static synchronized MySQLContainer<?> container() {
        if (container == null) {
            container = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
                    // 잠금 대기 확인(information_schema.innodb_trx)은 PROCESS 권한이 필요해 기본 'test' 계정 대신 root (#326)
                    .withUsername("root")
                    // README 실행 조건과 같은 문자 집합 · 정렬 (utf8mb4 / utf8mb4_0900_ai_ci)
                    .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");
            container.start();
        }
        return container;
    }

    private static String localUrl() {
        String url = System.getenv(URL_ENV);
        return url == null || url.isBlank() ? null : url.strip();
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }

    /** 개발용 스키마를 가리키면 바로 멈춘다. jdbc:mysql://host:port/스키마?옵션 */
    static void requireTestSchema(String jdbcUrl) {
        String path = URI.create(jdbcUrl.substring("jdbc:".length())).getPath();
        String schema = path == null ? "" : path.replaceFirst("^/", "");
        if (!schema.endsWith("_test")) {
            throw new IllegalStateException(URL_ENV + "의 스키마 이름은 _test로 끝나야 한다 (예: vet_crm_test). 지금: '"
                    + schema + "'");
        }
    }

    private static String withParams(String url, String params) {
        return url + (url.contains("?") ? "&" : "?") + params;
    }
}
