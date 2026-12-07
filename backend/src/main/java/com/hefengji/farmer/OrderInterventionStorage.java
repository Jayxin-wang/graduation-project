package com.hefengji.farmer;

import com.hefengji.admin.AdminDtos;
import com.hefengji.auth.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.List;

/** 售后介入数据库封装：订单事务锁与数据库唯一键共同防止重复记录和覆盖原始原因。 */
@Component
public class OrderInterventionStorage {
    private final OrderInterventionRepository repository;
    public OrderInterventionStorage(OrderInterventionRepository repository) { this.repository = repository; }
    public boolean ready() { return repository.ready(); }
    public List<OrderDtos.InterventionView> find(Long orderId) { return ready() ? repository.find(orderId) : List.of(); }
    public OrderDtos.InterventionView record(Long orderId, AdminDtos.AdminView admin, String reason) {
        if (!ready()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "售后介入数据表尚未升级，请先运行 scripts/Enable-OrderInterventions.ps1");
        if (!repository.find(orderId).isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "该订单已登记平台介入，请查看原有记录");
        Instant now = Instant.now(); repository.insert(orderId, admin.id(), admin.nickname(), reason, now);
        return new OrderDtos.InterventionView(orderId, admin.id(), admin.nickname(), reason, now, "RECORDED");
    }
    public void remove(Long orderId) { if (ready()) repository.remove(orderId); }
}
