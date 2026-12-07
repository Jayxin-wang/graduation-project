package com.hefengji.farmer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 使用显式SQL读写售后审计表。表尚未升级时不影响已有商城和订单功能，写操作给出升级提示。
 * 独立表和唯一键保留介入原因；不把原因塞入订单状态或浏览器缓存。
 */
@Repository
public class OrderInterventionRepository {
    private final JdbcTemplate jdbc;
    public OrderInterventionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public boolean ready() {
        return Boolean.TRUE.equals(jdbc.execute((java.sql.Connection connection) -> {
            try (var tables = connection.getMetaData().getTables(connection.getCatalog(), null, "order_interventions", new String[]{"TABLE"})) {
                if (tables.next()) return true;
            }
            // H2未启用数据库小写命名时会将表名转成大写；只用于独立测试环境兼容。
            try (var tables = connection.getMetaData().getTables(connection.getCatalog(), null, "ORDER_INTERVENTIONS", new String[]{"TABLE"})) { return tables.next(); }
        }));
    }
    public List<OrderDtos.InterventionView> find(Long orderId) {
        return jdbc.query("SELECT order_id,admin_id,admin_name,reason,created_at,status FROM order_interventions WHERE order_id=? ORDER BY created_at,id",
                (row, index) -> new OrderDtos.InterventionView(row.getLong("order_id"), row.getLong("admin_id"), row.getString("admin_name"), row.getString("reason"), row.getTimestamp("created_at").toInstant(), row.getString("status")), orderId);
    }
    public void insert(Long orderId, Long adminId, String adminName, String reason, Instant createdAt) {
        jdbc.update("INSERT INTO order_interventions(order_id,admin_id,admin_name,reason,status,created_at) VALUES (?,?,?,?,?,?)",
                orderId, adminId, adminName, reason, "RECORDED", Timestamp.from(createdAt));
    }
    public void remove(Long orderId) { jdbc.update("DELETE FROM order_interventions WHERE order_id=?", orderId); }
}
