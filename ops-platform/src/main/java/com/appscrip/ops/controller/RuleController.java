package com.appscrip.ops.controller;

import com.appscrip.ops.dto.request.RuleCreateRequest;
import com.appscrip.ops.dto.request.RuleUpdateRequest;
import com.appscrip.ops.dto.response.RuleResponse;
import com.appscrip.ops.service.RuleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rules")
public class RuleController {

    private final RuleService ruleService;

    public RuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    public List<RuleResponse> listAll() {
        return ruleService.listAll();
    }

    @GetMapping("/{id}")
    public RuleResponse getById(@PathVariable Long id) {
        return ruleService.getById(id);
    }

    @PostMapping
    public ResponseEntity<RuleResponse> create(@Valid @RequestBody RuleCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ruleService.create(request));
    }

    @PutMapping("/{id}")
    public RuleResponse update(@PathVariable Long id, @Valid @RequestBody RuleUpdateRequest request) {
        return ruleService.update(id, request);
    }

    @PatchMapping("/{id}/enabled")
    public RuleResponse toggleEnabled(@PathVariable Long id, @RequestParam boolean enabled) {
        return ruleService.toggleEnabled(id, enabled);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        ruleService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
