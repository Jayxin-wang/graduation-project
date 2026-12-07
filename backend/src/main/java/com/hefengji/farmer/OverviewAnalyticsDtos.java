package com.hefengji.farmer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 共用的只读统计响应，不包含买家姓名、电话、地址等订单隐私。 */
public final class OverviewAnalyticsDtos {
    private OverviewAnalyticsDtos() {}
    public record Totals(long orderCount, long paidOrderCount, long salesQuantity, BigDecimal salesAmount) {}
    public record Period(long paidOrderCount, long salesQuantity, BigDecimal salesAmount) {}
    public record DailyPoint(LocalDate date, long orderCount, long quantity, BigDecimal amount) {}
    public record Slice(String code, String label, long count) {}
    public record RankedProduct(String id, String name, long quantity, BigDecimal amount) {}
    public record Dashboard(int days, String timezone, Instant generatedAt, Totals totals, Period period,
                            List<DailyPoint> trend, List<Slice> orderStatuses, List<Slice> categories,
                            List<RankedProduct> topProducts) {}
}
