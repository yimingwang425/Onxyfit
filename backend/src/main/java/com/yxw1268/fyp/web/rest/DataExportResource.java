package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.DataExportService;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The signed-in user's own data, as a file. */
@RestController
public class DataExportResource {

    private final DataExportService exports;

    public DataExportResource(DataExportService exports) {
        this.exports = exports;
    }

    @GetMapping("/api/account/export")
    public ResponseEntity<Map<String, Object>> export() {
        String login = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        String file = "onyxfit-data-" + LocalDate.now(ZoneOffset.UTC) + ".json";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file + "\"")
            .body(exports.export(login));
    }
}
