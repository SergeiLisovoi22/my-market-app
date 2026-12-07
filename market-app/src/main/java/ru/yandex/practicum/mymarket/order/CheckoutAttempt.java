package ru.yandex.practicum.mymarket.order;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** A committed snapshot awaiting a definitive payment result. */
@Table("checkout_attempts")
public class CheckoutAttempt {
    @Id private Long id;
    @Column("operation_id") private String operationId;
    private String username;
    @Column("snapshot_json") private String snapshotJson;

    public CheckoutAttempt() { }
    public CheckoutAttempt(String operationId, String username, String snapshotJson) {
        this.operationId = operationId;
        this.username = username;
        this.snapshotJson = snapshotJson;
    }
    public Long getId() { return id; }
    public String getOperationId() { return operationId; }
    public String getUsername() { return username; }
    public String getSnapshotJson() { return snapshotJson; }
}
