
package com.crm.importapi.controller;

import com.crm.importapi.dto.CreateMappingRequest;
import com.crm.importapi.dto.UpdateMappingRequest;
import com.crm.importapi.dto.MappingResponse;
import com.crm.importapi.dto.MappingMapper;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.service.MappingService;
import com.crm.importapi.security.CurrentUserService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/mappings")
public class MappingController {

    private final MappingService mappingService;
    private final MappingMapper mappingMapper;
    private final CurrentUserService currentUserService;

    public MappingController(
            MappingService mappingService,
            MappingMapper mappingMapper,
            CurrentUserService currentUserService) {

        this.mappingService = mappingService;
        this.mappingMapper = mappingMapper;
        this.currentUserService = currentUserService;
    }

    // Create a new mapping
    @PostMapping
    public ResponseEntity<MappingResponse> createMapping(
            @Valid @RequestBody CreateMappingRequest request) {

        Long tenantId = currentUserService.getTenantId();
        Long userId = currentUserService.getUserId();

        ColumnMapping mapping = mappingService.createMapping(
                tenantId,
                userId,
                request.name(),
                request.mappingRules()
        );

        MappingResponse response = mappingMapper.toResponse(mapping);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // Get all mappings for the authenticated tenant
    @GetMapping
    public ResponseEntity<List<MappingResponse>> getAllMappings() {

        Long tenantId = currentUserService.getTenantId();

        List<MappingResponse> response =
                mappingService.getAllMappings(tenantId)
                        .stream()
                        .map(mappingMapper::toResponse)
                        .toList();

        return ResponseEntity.ok(response);
    }

    // Get a mapping by ID
    @GetMapping("/{id}")
    public ResponseEntity<MappingResponse> getMapping(
            @PathVariable Long id) {

        Long tenantId = currentUserService.getTenantId();

        ColumnMapping mapping =
                mappingService.getMapping(id, tenantId);

        return ResponseEntity.ok(
                mappingMapper.toResponse(mapping)
        );
    }

    // Update an existing mapping
    @PutMapping("/{id}")
    public ResponseEntity<MappingResponse> updateMapping(
            @PathVariable Long id,
            @Valid @RequestBody UpdateMappingRequest request) {

        Long tenantId = currentUserService.getTenantId();

        ColumnMapping mapping = mappingService.updateMapping(
                id,
                tenantId,
                request.name(),
                request.mappingRules()
        );

        return ResponseEntity.ok(
                mappingMapper.toResponse(mapping)
        );
    }

    // Delete a mapping
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMapping(
            @PathVariable Long id) {

        Long tenantId = currentUserService.getTenantId();

        mappingService.deleteMapping(id, tenantId);

        return ResponseEntity.noContent().build();
    }
}
