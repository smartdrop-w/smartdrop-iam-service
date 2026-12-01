package com.smart.drop.iam.config;

import com.smart.drop.iam.infrastructure.persistence.jpa.entities.RoleEntity;
import com.smart.drop.iam.infrastructure.persistence.jpa.entities.UserEntity;
import com.smart.drop.iam.infrastructure.persistence.jpa.repositories.RoleJpaRepository;
import com.smart.drop.iam.infrastructure.persistence.jpa.repositories.UserJpaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class IamDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(IamDataInitializer.class);

    private final UserJpaRepository userRepository;
    private final RoleJpaRepository roleRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public IamDataInitializer(UserJpaRepository userRepository, RoleJpaRepository roleRepository) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
    }

    @Override
    public void run(String... args) {
        log.info("[IAM Service] Verificando roles y cuentas demo iniciales...");

        RoleEntity roleUser = ensureRole("ROLE_USER", "Usuario Estándar");
        RoleEntity roleAdmin = ensureRole("ROLE_ADMIN", "Administrador Global");
        RoleEntity roleBrewer = ensureRole("ROLE_BREWER", "Operador Cervecero");

        String demoHash = passwordEncoder.encode("SmartDrop2026!");

        ensureDemoUser("Juan Pérez (Residencial)", "demo@smartdrop.io", demoHash, List.of(roleUser));
        ensureDemoUser("Carlos Bohórquez (Cerveza Bohórquez)", "brewer@bohorquez.pe", demoHash, List.of(roleBrewer, roleUser));
        ensureDemoUser("Marco Ochante (Admin)", "admin@smartdrop.io", demoHash, List.of(roleAdmin));

        log.info("[IAM Service] Cuentas demo y roles verificados correctamente.");
    }

    private RoleEntity ensureRole(String name, String description) {
        return roleRepository.findByName(name)
                .orElseGet(() -> roleRepository.save(new RoleEntity(name, description)));
    }

    private void ensureDemoUser(String fullName, String email, String encodedPassword, List<RoleEntity> roles) {
        UserEntity user = userRepository.findByEmail(email).orElse(null);
        if (user == null) {
            user = new UserEntity(fullName, email, encodedPassword);
            user.getRoles().addAll(roles);
            userRepository.save(user);
            return;
        }

        boolean changed = false;
        if (!passwordEncoder.matches("SmartDrop2026!", user.getPasswordHash())) {
            user.setPasswordHash(encodedPassword);
            changed = true;
        }
        for (RoleEntity role : roles) {
            boolean hasRole = user.getRoles().stream().anyMatch(r -> role.getName().equals(r.getName()));
            if (!hasRole) {
                user.getRoles().add(role);
                changed = true;
            }
        }
        if (changed) {
            userRepository.save(user);
        }
    }
}
