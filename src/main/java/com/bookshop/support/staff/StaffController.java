package com.bookshop.support.staff;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.approval.ApprovalAction;
import com.bookshop.support.approval.ApprovalRepository;
import com.bookshop.support.approval.entity.ApprovalRequest;
import com.bookshop.support.escalation.EscalationRepository;
import com.bookshop.support.escalation.StaffReplies;
import com.bookshop.support.escalation.entity.Escalation;
import com.bookshop.support.shop.CustomerRepository;
import com.bookshop.support.shop.OrderRepository;
import com.bookshop.support.shop.entity.Customer;
import com.bookshop.support.shop.entity.OrderDetail;
import com.bookshop.support.staff.dto.ApprovalViewDto;
import com.bookshop.support.staff.dto.DecisionRequestDto;
import com.bookshop.support.staff.dto.EscalationViewDto;
import com.bookshop.support.staff.dto.ReplyRequestDto;

/**
 * The staff API (SPEC 6.8): the approvals queue and staff decisions, and the escalation
 * tickets and staff replies.
 */
@RestController
@RequestMapping("/api/staff")
class StaffController {

    private final ApprovalRepository approvals;

    private final SupportDesk supportDesk;

    private final CustomerRepository customers;

    private final OrderRepository orders;

    private final EscalationRepository escalationRepository;

    private final StaffReplies staffReplies;

    StaffController(ApprovalRepository approvals, SupportDesk supportDesk, CustomerRepository customers,
            OrderRepository orders, EscalationRepository escalationRepository, StaffReplies staffReplies) {
        this.approvals = approvals;
        this.supportDesk = supportDesk;
        this.customers = customers;
        this.orders = orders;
        this.escalationRepository = escalationRepository;
        this.staffReplies = staffReplies;
    }

    /** All requests, or only those with the given status, oldest first. */
    @GetMapping("/approvals")
    List<ApprovalViewDto> approvals(@RequestParam(required = false) ApprovalRequest.@Nullable Status status) {
        Map<String, String> names = customers.findAll()
            .stream()
            .collect(Collectors.toMap(Customer::id, Customer::name));
        return approvals.findByStatus(status).stream().map(request -> view(request, names)).toList();
    }

    /**
     * Approve or decline. Idempotent: deciding an already decided request returns it unchanged.
     * 409 while a run on the chat is in progress, so the staff page can try again.
     */
    @PostMapping("/approvals/{id}")
    ApprovalViewDto decide(@PathVariable long id, @RequestBody @Valid DecisionRequestDto body) {
        ApprovalRequest request = supportDesk.decide(id, body.approve(), body.note())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no approval " + id));
        return view(request, customers.findAll().stream().collect(Collectors.toMap(Customer::id, Customer::name)));
    }

    /** All escalation tickets, newest first, each with its thread. */
    @GetMapping("/escalations")
    List<EscalationViewDto> escalations() {
        Map<String, String> names = customerNames();
        return escalationRepository.findAll().stream().map(ticket -> view(ticket, names)).toList();
    }

    /** A staff reply to an escalated chat, with an optional goodwill voucher code. */
    @PostMapping("/escalations/{id}/reply")
    EscalationViewDto reply(@PathVariable long id, @RequestBody @Valid ReplyRequestDto body) {
        Escalation ticket = staffReplies.reply(id, body.text(), body.voucherCode())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no escalation " + id));
        return view(ticket, customerNames());
    }

    private EscalationViewDto view(Escalation ticket, Map<String, String> names) {
        return new EscalationViewDto(ticket.id(), ticket.sessionId(), ticket.customerId(),
                names.getOrDefault(ticket.customerId(), ticket.customerId()), ticket.priority(), ticket.status(),
                ticket.summary(), ticket.triage(), escalationRepository.messages(ticket.id()), ticket.createdAt());
    }

    private Map<String, String> customerNames() {
        return customers.findAll().stream().collect(Collectors.toMap(Customer::id, Customer::name));
    }

    private ApprovalViewDto view(ApprovalRequest request, Map<String, String> names) {
        ApprovalAction action = request.action();
        OrderDetail order = orders.findDetail(action.orderId()).orElse(null);
        LocalDate deliveredOn = order == null ? null : order.deliveredOn();
        return new ApprovalViewDto(request.id(), request.sessionId(), request.customerId(),
                names.getOrDefault(request.customerId(), request.customerId()), action, action.describe(),
                action.amount(), order == null ? null : order.status(),
                deliveredOn == null ? null : ChronoUnit.DAYS.between(deliveredOn, LocalDate.now()), request.status(),
                request.staffNote(), request.createdAt(), request.decidedAt());
    }

}
