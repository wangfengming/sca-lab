package cn.wfm.lab.service.startup;

import java.math.BigDecimal;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 幂等初始化 demo 商品（id 1..20）与计数器记录，可被多个实例并发执行。 */
@Component
@Order(1)
public class ItemSeedService implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    public ItemSeedService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (int i = 1; i <= 20; i++) {
            jdbcTemplate.update(
                    """
                    INSERT IGNORE INTO lab_item(id, name, price, stock, updated_at)
                    VALUES (?, ?, ?, ?, NOW(3))
                    """,
                    i,
                    "实验商品-" + i,
                    new BigDecimal("9.90").multiply(BigDecimal.valueOf(i)),
                    100 + i);
        }
        jdbcTemplate.update("INSERT IGNORE INTO lab_counter(name, value) VALUES ('lock-demo', 0)");
    }
}
