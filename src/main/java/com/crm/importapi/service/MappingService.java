
package com.crm.importapi.service;

import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.TenantRepository;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class MappingService {

    private final ColumnMappingRepository mappingRepository;
    private final TenantRepository tenantRepository;
    private final AppUserRepository appUserRepository;
    private final JsonMapper jsonMapper;

    public MappingService(
            ColumnMappingRepository mappingRepository,
            TenantRepository tenantRepository,
            AppUserRepository appUserRepository,
            JsonMapper jsonMapper) {

        this.mappingRepository = mappingRepository;
        this.tenantRepository = tenantRepository;
        this.appUserRepository = appUserRepository;
        this.jsonMapper = jsonMapper;
    }

    // Create a new mapping
    public ColumnMapping createMapping(
            Long tenantId,
            Long userId,
            String name,
            String mappingRules) {

        String normalizedName = validateName(name);
        validateMappingRules(mappingRules);

        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Tenant not found"));

        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() ->
                        new EntityNotFoundException("User not found"));

        if (!user.getTenant().getId().equals(tenantId)) {
            throw new IllegalArgumentException(
                    "User does not belong to this tenant");
        }

        Integer version = 1;

        if (mappingRepository.existsByTenantIdAndNameAndVersion(
                tenantId, normalizedName, version)) {

            throw new IllegalArgumentException(
                    "A mapping with this name already exists");
        }

        ColumnMapping mapping = new ColumnMapping();
        mapping.setTenant(tenant);
        mapping.setCreatedBy(user);
        mapping.setName(normalizedName);
        mapping.setVersion(version);
        mapping.setMappingRules(mappingRules);
        mapping.setMappingFamilyId(UUID.randomUUID().toString());
        mapping.setDeleted(false);

        return mappingRepository.save(mapping);
    }

    // Get all active mappings belonging to a tenant
    @Transactional(readOnly = true)
    public List<ColumnMapping> getAllMappings(Long tenantId) {

        return mappingRepository.findAllByTenantId(tenantId)
                .stream()
                .filter(mapping ->
                        !Boolean.TRUE.equals(mapping.getDeleted()))
                .toList();
    }

    // Get one active mapping belonging to a tenant
    @Transactional(readOnly = true)
    public ColumnMapping getMapping(Long mappingId, Long tenantId) {

        return mappingRepository.findByIdAndTenantId(
                        mappingId, tenantId)
                .filter(mapping ->
                        !Boolean.TRUE.equals(mapping.getDeleted()))
                .orElseThrow(() ->
                        new EntityNotFoundException("Mapping not found"));
    }

    // Update by creating a new mapping version
    public ColumnMapping updateMapping(
            Long mappingId,
            Long tenantId,
            String name,
            String mappingRules) {

        ColumnMapping existingMapping = getMapping(mappingId, tenantId);

        String normalizedName = validateName(name);
        validateMappingRules(mappingRules);

        ColumnMapping latestMapping = mappingRepository
                .findTopByTenantIdAndMappingFamilyIdOrderByVersionDesc(
                        tenantId,
                        existingMapping.getMappingFamilyId()
                )
                .orElse(existingMapping);

        int nextVersion = latestMapping.getVersion() + 1;

        if (mappingRepository.existsByTenantIdAndNameAndVersion(
                tenantId, normalizedName, nextVersion)) {

            throw new IllegalArgumentException(
                    "This mapping version already exists");
        }

        ColumnMapping newVersion = new ColumnMapping();

        newVersion.setTenant(existingMapping.getTenant());
        newVersion.setCreatedBy(existingMapping.getCreatedBy());
        newVersion.setMappingFamilyId(
                existingMapping.getMappingFamilyId()
        );
        newVersion.setName(normalizedName);
        newVersion.setVersion(nextVersion);
        newVersion.setMappingRules(mappingRules);
        newVersion.setDeleted(false);

        return mappingRepository.save(newVersion);
    }

    // Soft delete a mapping
    public void deleteMapping(Long mappingId, Long tenantId) {

        ColumnMapping mapping = getMapping(mappingId, tenantId);

        mapping.setDeleted(true);

        mappingRepository.save(mapping);
    }

    // Validate mapping name
    private String validateName(String name) {

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Mapping name cannot be empty");
        }

        String normalizedName = name.trim();

        if (normalizedName.length() > 150) {
            throw new IllegalArgumentException(
                    "Mapping name cannot exceed 150 characters");
        }

        return normalizedName;
    }

    // Validate mapping rules JSON
    private void validateMappingRules(String mappingRules) {

        if (mappingRules == null || mappingRules.isBlank()) {
            throw new IllegalArgumentException(
                    "Mapping rules are required");
        }

        try {
            JsonNode jsonNode = jsonMapper.readTree(mappingRules);

            if (jsonNode == null || !jsonNode.isObject()) {
                throw new IllegalArgumentException(
                        "Mapping rules must be a JSON object");
            }

        } catch (JacksonException exception) {
            throw new IllegalArgumentException(
                    "Invalid JSON mapping rules");
        }
    }
}
