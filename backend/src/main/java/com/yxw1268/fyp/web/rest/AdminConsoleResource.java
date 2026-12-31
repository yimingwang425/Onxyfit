package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.AdminService;
import com.yxw1268.fyp.service.SupportService;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The admin console: how the app is doing, and the support inbox. Administrators only, here and in the URL rules. */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasAuthority(\"" + AuthoritiesConstants.ADMIN + "\")")
public class AdminConsoleResource {

    private final AdminService admin;
    private final SupportService support;

    public AdminConsoleResource(AdminService admin, SupportService support) {
        this.admin = admin;
        this.support = support;
    }

    public record Reply(String text) {}

    public record State(boolean closed) {}

    @GetMapping("/overview")
    public AdminService.Overview overview() {
        return admin.overview();
    }

    /** {@code GET /api/admin/support?closed=false} : the inbox, who is waiting first. */
    @GetMapping("/support")
    public List<SupportService.InboxItem> inbox(@RequestParam(name = "closed", defaultValue = "false") boolean closed) {
        return support.inbox(closed);
    }

    @GetMapping("/support/{id}")
    public SupportService.Detail conversation(@PathVariable("id") Long id) {
        return support.open(id);
    }

    @PostMapping("/support/{id}/reply")
    public SupportService.Detail reply(@PathVariable("id") Long id, @RequestBody Reply reply) {
        return support.reply(id, reply.text());
    }

    @PutMapping("/support/{id}")
    public SupportService.Detail setClosed(@PathVariable("id") Long id, @RequestBody State state) {
        return support.setClosed(id, state.closed());
    }
}
