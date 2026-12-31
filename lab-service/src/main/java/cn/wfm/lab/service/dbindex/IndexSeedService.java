package cn.wfm.lab.service.dbindex;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 后台灌 100 万条实验订单（幂等、多实例安全），供 EXPLAIN / 索引实验使用。 */
@Service
public class IndexSeedService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IndexSeedService.class);
    public static final int TOTAL_ROWS = 1_000_000;
    private static final String INSERT_SQL =
            """
            INSERT INTO lab_orders(user_id, status, created_at, amount, remark) VALUES (?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();

    public IndexSeedService(JdbcTemplate jdbcTemplate, DataSource dataSource) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                seed();
                                ready.complete(null);
                            } catch (Throwable e) {
                                log.error("索引实验数据初始化失败", e);
                                ready.completeExceptionally(e);
                            }
                        },
                        "index-seed");
        thread.setDaemon(true);
        thread.start();
    }

    public void awaitReady() {
        try {
            ready.get(180, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("索引实验数据准备失败: " + e.getMessage(), e);
        }
    }

    private void seed() throws Exception {
        // GET_LOCK 是连接级别的锁：必须用同一个连接持有并在最后释放
        try (Connection lockConn = dataSource.getConnection()) {
            boolean locked = false;
            try (PreparedStatement lock =
                            lockConn.prepareStatement(
                                    "SELECT GET_LOCK('sca_lab_seed_orders', 150)");
                    ResultSet rs = lock.executeQuery()) {
                locked = rs.next() && rs.getInt(1) == 1;
            }
            if (!locked) {
                throw new IllegalStateException("等待 MySQL 灌数锁超时（另一个实例可能正在初始化 lab_orders）");
            }
            try {
                Long count =
                        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM lab_orders", Long.class);
                if (count == null || count < TOTAL_ROWS) {
                    long start = System.currentTimeMillis();
                    jdbcTemplate.update("DELETE FROM lab_orders");
                    insertRows();
                    log.info(
                            "已灌入 {} 条 lab_orders 实验数据，耗时 {} ms",
                            TOTAL_ROWS,
                            System.currentTimeMillis() - start);
                }
            } finally {
                try (PreparedStatement release =
                        lockConn.prepareStatement("SELECT RELEASE_LOCK('sca_lab_seed_orders')")) {
                    release.executeQuery();
                }
            }
        }
    }

    private void insertRows() {
        LocalDateTime base = LocalDateTime.of(2025, 1, 1, 0, 0, 0);
        List<Object[]> batch = new ArrayList<>(2000);
        for (int i = 0; i < TOTAL_ROWS; i++) {
            long userId = i % 1000 + 1;
            int status = (i / 1000) % 5;
            Timestamp createdAt = Timestamp.valueOf(base.plusSeconds(i));
            BigDecimal amount = BigDecimal.valueOf((i % 500) * 3L + 10);
            String remark = String.format("goods-%04d-batch-%03d", i % 500, i % 100);
            batch.add(new Object[] {userId, status, createdAt, amount, remark});
            if (batch.size() == 2000) {
                jdbcTemplate.batchUpdate(INSERT_SQL, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            jdbcTemplate.batchUpdate(INSERT_SQL, batch);
        }
    }
}
