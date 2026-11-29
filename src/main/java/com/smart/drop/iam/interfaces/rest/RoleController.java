package com.smart.drop.iam.interfaces.rest;

import com.smart.drop.iam.application.services.RoleService;
import com.smart.drop.iam.domain.model.Role;
import com.smart.drop.iam.interfaces.rest.dto.RoleResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Controlador REST para consultar el catálogo oficial de roles RBAC.
 */
@Tag(name = "Role Management (RBAC)", description = "Consulta del catálogo de roles RBAC del sistema")
@RestController
@RequestMapping("/api/v1/iam/roles")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @Operation(summary = "Listar todos los roles", description = "Retorna el catálogo completo de roles disponibles en la plataforma.")
    @GetMapping
    public ResponseEntity<List<RoleResponseDto>> getAllRoles() {
        List<RoleResponseDto> roles = roleService.getAllRoles()
                .stream()
                .map(this::toRoleResponseDto)
                .toList();
        return ResponseEntity.ok(roles);
    }

    private RoleResponseDto toRoleResponseDto(Role role) {
        return new RoleResponseDto(
                role.getId(),
                role.getName(),
                role.getDescription()
        );
    }
}
