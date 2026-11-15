package org.cthub.backend.notification;

import org.cthub.backend.exception.ApiException;
import org.cthub.backend.model.User;
import org.cthub.backend.notification.model.NewEventAlert;
import org.cthub.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NewEventAlertServiceTest {

    @Mock
    private NewEventAlertRepository repository;
    @Mock
    private UserRepository userRepository;

    private NewEventAlertService service;

    @BeforeEach
    void setUp() {
        service = new NewEventAlertService(repository, userRepository);
    }

    @Test
    void returnsDisabledDefaultWhenNoRuleExists() {
        when(repository.findByUserId(1L)).thenReturn(Optional.empty());

        NewEventAlert alert = service.get(1L);

        assertThat(alert.isEnabled()).isFalse();
        assertThat(alert.getCountries()).isEmpty();
        assertThat(alert.getStages()).isEmpty();
    }

    @Test
    void createsNewRuleWithNormalizedValuesWhenNoneExists() {
        when(repository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userRepository.getReferenceById(1L)).thenReturn(new User());
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(inv -> inv.getArgument(0));

        NewEventAlert alert = service.update(1L, true, List.of("at", "de"), List.of("regional"));

        assertThat(alert.isEnabled()).isTrue();
        assertThat(alert.getCountries()).containsExactlyInAnyOrder("AT", "DE");
        assertThat(alert.getStages()).containsExactly("REGIONAL");
    }

    @Test
    void emptyListsMeanAll() {
        when(repository.findByUserId(1L)).thenReturn(Optional.empty());
        when(userRepository.getReferenceById(1L)).thenReturn(new User());
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(inv -> inv.getArgument(0));

        NewEventAlert alert = service.update(1L, true, List.of(), List.of());

        assertThat(alert.getCountries()).isEmpty();
        assertThat(alert.getStages()).isEmpty();
    }

    @Test
    void rejectsUnknownCountry() {
        assertThatThrownBy(() -> service.update(1L, true, List.of("US"), List.of()))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("US");
    }

    @Test
    void rejectsUnknownStage() {
        assertThatThrownBy(() -> service.update(1L, true, List.of(), List.of("GROUP")))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("GROUP");
    }

    @Test
    void updatesExistingRuleInPlace() {
        NewEventAlert existing = NewEventAlert.builder().userId(1L).enabled(false).countries(List.of()).stages(List.of()).build();
        when(repository.findByUserId(1L)).thenReturn(Optional.of(existing));
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(inv -> inv.getArgument(0));

        NewEventAlert alert = service.update(1L, true, List.of("CH"), List.of());

        assertThat(alert).isSameAs(existing);
        assertThat(alert.isEnabled()).isTrue();
        assertThat(alert.getCountries()).containsExactly("CH");
    }
}
