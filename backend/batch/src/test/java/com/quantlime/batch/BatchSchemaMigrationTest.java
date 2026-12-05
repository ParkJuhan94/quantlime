package com.quantlime.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.quantlime.batch.common.BatchMetadataChecker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.batch.jdbc.autoconfigure.BatchDataSourceScriptDatabaseInitializer;
import org.springframework.boot.batch.jdbc.autoconfigure.BatchJdbcProperties;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.incrementer.MySQLMaxValueIncrementer;

/**
 * Spring Batch 6의 시퀀스 이름 변경(BATCH_JOB_SEQ → BATCH_JOB_INSTANCE_SEQ)을 운영과 같은 설정으로 검증한다(2026-12, Boot 4 이전).
 *
 * <p>표준 스키마만 쓰면 운영 DB에 빈 BATCH_JOB_INSTANCE_SEQ가 새로 생겨 다음 JobInstance ID가 1부터 다시 시작하고 기존 행과
 * PK가 충돌한다. {@code batch/schema-mysql.sql}이 맨 앞 RENAME으로 이를 막는지, Boot의 실제 초기화 클래스
 * ({@link BatchDataSourceScriptDatabaseInitializer})와 application.yml과 같은 값(schema, continue-on-error)으로 본다.
 * 컨테이너는 다른 배치 통합 테스트와 공유하고 시나리오마다 새 데이터베이스를 만든다.
 */
@Tag("integration")
class BatchSchemaMigrationTest {

    private static final AtomicInteger DATABASE_SEQ = new AtomicInteger();

    @Test
    @DisplayName("[Batch 5 스키마(운영 DB)를 기동 스크립트가 옮겨 시퀀스 값을 잇고, 다음 JobInstance ID가 기존 ID와 겹치지 않는다]")
    void migratesBatch5SchemaKeepingSequence() {
        // given - 운영 DB 상태: Batch 5 스키마에 JobInstance가 41개까지 만들어져 있다
        DataSource dataSource = newDatabase();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource("batch/schema-mysql-batch5.sql")).execute(dataSource);
        jdbc.update("update BATCH_JOB_SEQ set ID = 41");
        jdbc.update("insert into BATCH_JOB_INSTANCE (JOB_INSTANCE_ID, VERSION, JOB_NAME, JOB_KEY) "
            + "values (41, 0, 'scoreRebuildJob', 'key-41')");

        // when - Boot 4 기동 때의 스키마 초기화
        initializeSchema(dataSource);

        // then
        assertThat(tableExists(jdbc, "BATCH_JOB_SEQ")).isFalse();
        assertThat(jdbc.queryForObject("select ID from BATCH_JOB_INSTANCE_SEQ", Long.class)).isEqualTo(41L);
        assertThat(new MySQLMaxValueIncrementer(dataSource, "BATCH_JOB_INSTANCE_SEQ", "ID").nextLongValue())
            .isEqualTo(42L);
        assertThat(missingTables(jdbc)).isEmpty();
    }

    @Test
    @DisplayName("[이미 옮긴 DB에서 다시 기동해도 시퀀스 값과 테이블이 그대로다(멱등)]")
    void isIdempotentOnRestart() {
        // given
        DataSource dataSource = newDatabase();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource("batch/schema-mysql-batch5.sql")).execute(dataSource);
        jdbc.update("update BATCH_JOB_SEQ set ID = 41");
        initializeSchema(dataSource);

        // when - 재기동
        initializeSchema(dataSource);

        // then
        assertThat(jdbc.queryForObject("select ID from BATCH_JOB_INSTANCE_SEQ", Long.class)).isEqualTo(41L);
        assertThat(jdbc.queryForObject("select count(*) from BATCH_JOB_INSTANCE_SEQ", Integer.class)).isEqualTo(1);
        assertThat(missingTables(jdbc)).isEmpty();
    }

    @Test
    @DisplayName("[빈 DB(새 서버·테스트)에서는 Batch 6 표준 스키마가 그대로 만들어진다]")
    void createsStandardSchemaOnEmptyDatabase() {
        // given
        DataSource dataSource = newDatabase();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // when
        initializeSchema(dataSource);

        // then
        assertThat(tableExists(jdbc, "BATCH_JOB_SEQ")).isFalse();
        assertThat(jdbc.queryForObject("select ID from BATCH_JOB_INSTANCE_SEQ", Long.class)).isZero();
        assertThat(missingTables(jdbc)).isEmpty();
    }

    /** application.yml의 spring.batch.jdbc.* 값과 같게 맞춘다. */
    private static void initializeSchema(DataSource dataSource) {
        BatchJdbcProperties properties = new BatchJdbcProperties();
        properties.setInitializeSchema(DatabaseInitializationMode.ALWAYS);
        properties.setSchema("classpath:batch/schema-mysql.sql");
        properties.setContinueOnError(true);
        new BatchDataSourceScriptDatabaseInitializer(dataSource, properties).initializeDatabase();
    }

    private static DataSource newDatabase() {
        String name = "batch_migration_" + DATABASE_SEQ.incrementAndGet();
        DriverManagerDataSource root = dataSource(BatchIntegrationTestSupport.MYSQL.getJdbcUrl(), "root");
        new JdbcTemplate(root).execute("create database " + name);
        String url = BatchIntegrationTestSupport.MYSQL.getJdbcUrl()
            .replace("/" + BatchIntegrationTestSupport.MYSQL.getDatabaseName(), "/" + name);
        return dataSource(url, "root");
    }

    private static DriverManagerDataSource dataSource(String url, String username) {
        // Testcontainers MySQL은 root 비밀번호를 컨테이너 비밀번호와 같게 둔다
        return new DriverManagerDataSource(url, username, BatchIntegrationTestSupport.MYSQL.getPassword());
    }

    private static boolean tableExists(JdbcTemplate jdbc, String table) {
        Integer count = jdbc.queryForObject("select count(*) from information_schema.tables "
            + "where table_schema = database() and upper(table_name) = ?", Integer.class, table.toUpperCase(Locale.ROOT));
        return count != null && count > 0;
    }

    private static List<String> missingTables(JdbcTemplate jdbc) {
        return new BatchMetadataChecker(jdbc, new SimpleMeterRegistry()).findMissingTables();
    }
}
