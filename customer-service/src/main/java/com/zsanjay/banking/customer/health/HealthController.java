package com.zsanjay.banking.customer.health;

import com.zsanjay.banking.customer.api.HealthApi;
import com.zsanjay.banking.customer.api.model.HealthResponse;
import com.zsanjay.banking.customer.api.model.HealthStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@RestController
public class HealthController implements HealthApi {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    private static final int VALIDATION_TIMEOUT_SECONDS = 2;

    private final DataSource dataSource;
    private final String serviceName;

    public HealthController(DataSource dataSource, @Value("${spring.application.name}") String serviceName) {
        this.dataSource = dataSource;
        this.serviceName = serviceName;
    }

    @Override
    public ResponseEntity<HealthResponse> getHealth() {
        HealthStatus database = checkDatabase();
        HealthResponse body = new HealthResponse(
                serviceName, database, database, OffsetDateTime.now(ZoneOffset.UTC));
        HttpStatus httpStatus = database == HealthStatus.UP ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(httpStatus).body(body);
    }

    private HealthStatus checkDatabase() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(VALIDATION_TIMEOUT_SECONDS) ? HealthStatus.UP : HealthStatus.DOWN;
        } catch (SQLException e) {
            log.warn("Database health check failed: {}", e.getMessage());
            return HealthStatus.DOWN;
        }
    }
}
