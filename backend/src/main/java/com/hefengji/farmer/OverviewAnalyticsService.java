package com.hefengji.farmer;

import com.hefengji.auth.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static com.hefengji.farmer.OverviewAnalyticsDtos.*;

/** 从既有商品和订单实时汇总，不创建统计表，也不修改业务数据。 */
@Service
public class OverviewAnalyticsService {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final List<String> CATEGORIES = List.of("蔬菜", "水果", "粮油", "菌菇", "禽蛋鲜肉", "川海生鲜", "乳制鲜品", "清野芳集", "礼盒");
    private static final List<String> STATES = List.of("UNPAID", "PAID", "PARTIAL_SHIPPED", "SHIPPED", "COMPLETED", "CANCELLED", "REFUNDED", "AFTER_SALE");
    private static final List<String> LABELS = List.of("待付款", "待发货", "部分发货", "待收货", "已完成", "已取消", "已退款", "售后关闭");
    private final OverviewAnalyticsRepository repository;
    public OverviewAnalyticsService(OverviewAnalyticsRepository repository) { this.repository = repository; }

    @Transactional(readOnly = true)
    public Dashboard dashboard(Long ownerId, int days) { return dashboardAt(ownerId, days, Instant.now()); }

    /** 接收指定时刻，便于测试北京时间零点与补零，不改变系统时钟。 */
    Dashboard dashboardAt(Long ownerId, int days, Instant now) {
        if (days != 7 && days != 30) throw new ApiException(HttpStatus.BAD_REQUEST, "统计范围仅支持最近 7 天或 30 天");
        LocalDate today = now.atZone(ZONE).toLocalDate();
        LocalDate first = today.minusDays(days - 1L);
        Instant start = first.atStartOfDay(ZONE).toInstant(), end = today.plusDays(1).atStartOfDay(ZONE).toInstant();
        Map<LocalDate, DayAccumulator> daily = new LinkedHashMap<>();
        for (int index = 0; index < days; index++) daily.put(first.plusDays(index), new DayAccumulator());
        var dailyRows = repository.dailySales(ownerId, start, end);
        dailyRows.forEach(row -> {
            DayAccumulator day = daily.get(row.getCreatedAt().atZone(ZONE).toLocalDate());
            if (day != null) { day.orders.add(row.getOrderId()); day.quantity += row.getQuantity(); day.amount = day.amount.add(row.getAmount()); }
        });
        List<DailyPoint> trend = daily.entrySet().stream().map(entry -> new DailyPoint(entry.getKey(), entry.getValue().orders.size(),
                entry.getValue().quantity, entry.getValue().amount)).toList();
        // 多件商品仍按订单编号去重，不能把商品明细行数当作订单数量。
        long periodOrders = dailyRows.stream().map(OverviewAnalyticsRepository.DailySale::getOrderId).distinct().count();
        Period period = new Period(periodOrders, trend.stream().mapToLong(DailyPoint::quantity).sum(),
                trend.stream().map(DailyPoint::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        Map<String, Long> stateCounts = new HashMap<>();
        repository.orderStatuses(ownerId).forEach(row -> stateCounts.put(row.getCode(), row.getCount()));
        List<Slice> statuses = new ArrayList<>();
        for (int index = 0; index < STATES.size(); index++) statuses.add(new Slice(STATES.get(index), LABELS.get(index), stateCounts.getOrDefault(STATES.get(index), 0L)));
        Map<String, Long> counts = new LinkedHashMap<>();
        CATEGORIES.forEach(category -> counts.put(category, 0L));
        repository.categories(ownerId).forEach(row -> counts.put(row.getCode(), row.getCount()));
        var sales = repository.totals(ownerId);
        Totals totals = new Totals(statuses.stream().mapToLong(Slice::count).sum(), sales.getOrderCount(),
                sales.getQuantity() == null ? 0 : sales.getQuantity(), sales.getAmount() == null ? BigDecimal.ZERO : sales.getAmount());
        return new Dashboard(days, ZONE.getId(), now, totals, period, trend, statuses,
                counts.entrySet().stream().map(entry -> new Slice(entry.getKey(), entry.getKey(), entry.getValue())).toList(),
                repository.topProducts(ownerId, PageRequest.of(0, 5)).stream().map(row -> new RankedProduct(row.getId(), row.getName(), row.getQuantity(), row.getAmount())).toList());
    }
    private static final class DayAccumulator {
        final Set<Long> orders = new HashSet<>(); long quantity; BigDecimal amount = BigDecimal.ZERO;
    }
}
