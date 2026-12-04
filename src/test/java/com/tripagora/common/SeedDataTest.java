package com.tripagora.common;

import com.tripagora.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// 운영 프로필이 기동할 때 넣는 지역·태그 기본 데이터 SQL을 Hibernate가 만든 MySQL 스키마에 실행해 본다
class SeedDataTest extends IntegrationTest {
    // 앱 constants/Regions.ts·Tags.ts의 개수
    private static final int REGION_COUNT = 267;
    private static final int TOP_REGION_COUNT = 17;
    private static final int TAG_COUNT = 21;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("기본 데이터 SQL을 두 번 실행해도 지역·태그 개수가 앱 상수와 같다")
    void seedsSameRowsWhenRunTwice() {
        runSeed();
        runSeed();

        assertThat(count("SELECT COUNT(*) FROM region")).isEqualTo(REGION_COUNT);
        assertThat(count("SELECT COUNT(*) FROM region WHERE level = 1 AND parent_id IS NULL")).isEqualTo(TOP_REGION_COUNT);
        assertThat(count("SELECT COUNT(*) FROM tag")).isEqualTo(TAG_COUNT);
    }

    @Test
    @DisplayName("시·군·구는 모두 있는 시·도를 부모로 가진다")
    void everyChildRegionHasTopRegionParent() {
        runSeed();

        assertThat(count("SELECT COUNT(*) FROM region c LEFT JOIN region p ON c.parent_id = p.id " +
                "WHERE c.level = 2 AND (p.id IS NULL OR p.level <> 1)")).isZero();
        assertThat(count("SELECT COUNT(*) FROM region WHERE level = 2")).isEqualTo(REGION_COUNT - TOP_REGION_COUNT);
    }

    @Test
    @DisplayName("한글 이름이 깨지지 않고 앱과 같은 ID로 들어간다")
    void storesKoreanNamesWithAppIds() {
        runSeed();

        Map<String, Object> gangnam = jdbcTemplate.queryForMap("SELECT name, parent_id FROM region WHERE id = 101");
        assertThat(gangnam.get("name")).isEqualTo("강남구");
        assertThat(((Number) gangnam.get("parent_id")).longValue()).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM region WHERE id = 1702", String.class)).isEqualTo("제주시");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM tag WHERE id = 1", String.class)).isEqualTo("휴양·힐링");
    }

    private void runSeed() {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/seed/region.sql"), new ClassPathResource("db/seed/tag.sql"));
        populator.setSqlScriptEncoding("UTF-8");
        populator.execute(dataSource);
    }

    private int count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }
}
