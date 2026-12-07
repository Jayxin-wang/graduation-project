package com.hefengji.farmer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/**
 * 在原 product_comments 表上增量扩展评分，不拆散已有农户回复记录。
 * 新字段使用显式 SQL 读写：尚未执行升级脚本时，商城、订单和原评论管理仍可正常运行。
 */
@Repository
public class ProductReviewRepository {
    private final JdbcTemplate jdbc;
    public ProductReviewRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Row(Long id, Long orderItemId, String productId, Long buyerId, String nickname, String content,
                      BigDecimal productRating, BigDecimal logisticsRating, BigDecimal serviceRating, BigDecimal overallRating,
                      List<String> images, Instant createdAt, String reply, Instant repliedAt) {}

    /** 不缓存未升级结果，执行数据库升级后不用重启就能识别新字段。 */
    public boolean ready() {
        return Boolean.TRUE.equals(jdbc.execute((Connection connection) -> {
            Set<String> required = Set.of("order_item_id", "product_rating", "logistics_rating", "service_rating", "overall_rating", "images");
            for (String table : List.of("product_comments", "PRODUCT_COMMENTS")) {
                Set<String> found = new HashSet<>();
                try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, null)) {
                    while (columns.next()) found.add(columns.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                }
                if (!found.containsAll(required)) continue;
                // 升级必须完整：自营商品允许无农户编号，并由唯一索引兜底防止并发重复评价。
                boolean nullableFarmer = false;
                try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, null)) {
                    while (columns.next()) if ("farmer_id".equalsIgnoreCase(columns.getString("COLUMN_NAME")))
                        nullableFarmer = columns.getInt("NULLABLE") == DatabaseMetaData.columnNullable;
                }
                if (!nullableFarmer) continue;
                try (var indexes = connection.getMetaData().getIndexInfo(connection.getCatalog(), null, table, true, false)) {
                    while (indexes.next()) if ("uk_review_order_item".equalsIgnoreCase(indexes.getString("INDEX_NAME"))
                            && "order_item_id".equalsIgnoreCase(indexes.getString("COLUMN_NAME"))) return true;
                }
            }
            return false;
        }));
    }

    public Map<Long, Long> reviewIds(Collection<Long> itemIds) {
        if (itemIds.isEmpty() || !ready()) return Map.of();
        String slots = String.join(",", Collections.nCopies(itemIds.size(), "?"));
        Map<Long, Long> result = new HashMap<>();
        jdbc.query("SELECT id,order_item_id FROM product_comments WHERE order_item_id IN (" + slots + ")",
                (org.springframework.jdbc.core.RowCallbackHandler) row -> result.put(row.getLong("order_item_id"), row.getLong("id")), itemIds.toArray());
        return result;
    }
    public boolean existsForItem(Long itemId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM product_comments WHERE order_item_id=?", Boolean.class, itemId));
    }
    public List<Row> ownReviews(Long orderId, Long buyerId) {
        return jdbc.query("SELECT c.* FROM product_comments c JOIN shop_order_items i ON i.id=c.order_item_id WHERE i.order_id=? AND c.buyer_id=? ORDER BY c.id", this::row, orderId, buyerId);
    }
    /** 当前页批量读取评分与返图；仍在 SQL 层校验农户归属，兼容尚未升级的旧数据库。 */
    public Map<Long, Row> farmerReviews(Long farmerId, Collection<Long> commentIds) {
        if (commentIds.isEmpty() || !ready()) return Map.of();
        String slots = String.join(",", Collections.nCopies(commentIds.size(), "?"));
        List<Object> arguments = new ArrayList<>();
        arguments.add(farmerId); arguments.addAll(commentIds);
        Map<Long, Row> result = new HashMap<>();
        for (Row review : jdbc.query("SELECT * FROM product_comments WHERE farmer_id=? AND id IN (" + slots + ")",
                this::row, arguments.toArray())) result.put(review.id(), review);
        return result;
    }

    /** 管理员查看全平台评论页的评分与返图，不限制商品所属农户。 */
    public Map<Long, Row> adminReviews(Collection<Long> commentIds) {
        if (commentIds.isEmpty() || !ready()) return Map.of();
        String slots = String.join(",", Collections.nCopies(commentIds.size(), "?"));
        Map<Long, Row> result = new HashMap<>();
        for (Row review : jdbc.query("SELECT * FROM product_comments WHERE id IN (" + slots + ")",
                this::row, commentIds.toArray())) result.put(review.id(), review);
        return result;
    }

    public List<Row> publicPage(String productId, boolean withImages, int page, int size) {
        String filter = withImages ? " AND COALESCE(images,'') <> ''" : "";
        return jdbc.query("SELECT * FROM product_comments WHERE product_id=? AND order_item_id IS NOT NULL" + filter + " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                this::row, productId, size, (long) page * size);
    }
    public ReviewDtos.Summary summary(String productId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS review_count,
                       COALESCE(SUM(CASE WHEN COALESCE(images,'') <> '' THEN 1 ELSE 0 END),0) AS image_count,
                       AVG(overall_rating) AS overall_rating, AVG(product_rating) AS product_rating,
                       AVG(logistics_rating) AS logistics_rating, AVG(service_rating) AS service_rating
                FROM product_comments WHERE product_id=? AND order_item_id IS NOT NULL
                """, (row, index) -> new ReviewDtos.Summary(row.getLong("review_count"), row.getLong("image_count"),
                score(row, "overall_rating"), score(row, "product_rating"), score(row, "logistics_rating"), score(row, "service_rating")), productId);
    }
    public Row insert(FarmerOrderItem item, String nickname, ReviewDtos.Input input, BigDecimal overall, List<String> images) {
        Instant now = Instant.now();
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO product_comments(product_id,farmer_id,buyer_id,product_name,buyer_nickname,content,reply,created_at,
                                                 order_item_id,product_rating,logistics_rating,service_rating,overall_rating,images)
                    VALUES (?,?,?,?,?,?,'',?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, item.productId);
            if (item.farmerId == null) statement.setNull(2, Types.BIGINT); else statement.setLong(2, item.farmerId);
            statement.setLong(3, item.buyerId); statement.setString(4, item.productName);
            statement.setString(5, nickname); statement.setString(6, input.content().strip());
            statement.setTimestamp(7, Timestamp.from(now)); statement.setLong(8, item.id);
            statement.setBigDecimal(9, input.productRating()); statement.setBigDecimal(10, input.logisticsRating());
            statement.setBigDecimal(11, input.serviceRating()); statement.setBigDecimal(12, overall);
            // 首尾换行使公开图片查询能够精确匹配整条 URL，而非文件名子串。
            statement.setString(13, images.isEmpty() ? "" : "\n" + String.join("\n", images) + "\n");
            return statement;
        }, key);
        return jdbc.queryForObject("SELECT * FROM product_comments WHERE id=?", this::row, Objects.requireNonNull(key.getKey()).longValue());
    }
    public boolean imagePublished(String url) {
        if (!ready()) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM product_comments WHERE order_item_id IS NOT NULL AND images LIKE ?",
                Boolean.class, "%\n" + url + "\n%"));
    }
    private Row row(ResultSet result, int index) throws SQLException {
        String images = result.getString("images");
        Timestamp replied = result.getTimestamp("replied_at");
        return new Row(result.getLong("id"), result.getLong("order_item_id"), result.getString("product_id"), result.getLong("buyer_id"),
                result.getString("buyer_nickname"), result.getString("content"), result.getBigDecimal("product_rating"),
                result.getBigDecimal("logistics_rating"), result.getBigDecimal("service_rating"), result.getBigDecimal("overall_rating"),
                images == null ? List.of() : images.lines().filter(value -> !value.isBlank()).toList(),
                result.getTimestamp("created_at").toInstant(), result.getString("reply"), replied == null ? null : replied.toInstant());
    }
    private static BigDecimal score(ResultSet row, String field) throws SQLException {
        BigDecimal value = row.getBigDecimal(field);
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
