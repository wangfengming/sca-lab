package cn.wfm.lab.service.dbindex;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;

/** dbindex 域的请求 DTO 与响应 VO。EXPLAIN 与样本行沿用 MySQL 返回的列名。 */
public final class IndexDtos {

    private IndexDtos() {}

    @Builder
    public record IndexParams(
            Integer userId,
            Integer status,
            String from,
            String remark,
            String remarkPrefix,
            String contains,
            Integer offset) {}

    @Builder
    public record IndexExplainRequest(
            String caseKey,
            Integer userId,
            Integer status,
            String from,
            String remark,
            String remarkPrefix,
            String contains,
            Integer offset) {}

    @Builder
    public record IndexCaseView(
            String key,
            String title,
            String question,
            String tip,
            String expected,
            String sqlTemplate,
            IndexParams defaults) {}

    @Builder
    public record IndexCasesResponse(List<IndexCaseView> cases, int totalRows, int instancePort) {}

    @Builder
    public record IndexExplainRow(
            Long id,
            @JsonProperty("select_type") String selectType,
            String table,
            String type,
            @JsonProperty("possible_keys") String possibleKeys,
            String key,
            @JsonProperty("key_len") String keyLen,
            String ref,
            Long rows,
            Double filtered,
            @JsonProperty("Extra") String extra) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Builder
    public record IndexSampleRow(
            Long id,
            @JsonProperty("user_id") Long userId,
            Integer status,
            @JsonProperty("created_at") LocalDateTime createdAt,
            BigDecimal amount,
            String remark) {}

    @Builder
    public record IndexExplainResponse(
            String caseKey,
            String title,
            String question,
            String tip,
            String expected,
            String sql,
            List<Object> args,
            List<IndexExplainRow> explain,
            String explainAnalyze,
            long elapsedMs,
            int rowCount,
            List<IndexSampleRow> sample,
            IndexParams defaults,
            int totalRows) {}
}
