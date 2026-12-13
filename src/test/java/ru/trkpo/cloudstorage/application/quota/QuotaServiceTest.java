package ru.trkpo.cloudstorage.application.quota;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuotaServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final Instant CREATED_AT = Instant.parse("2025-01-02T03:04:05Z");

    @Mock
    private UserRepository userRepository;
    @Mock
    private CachePort cachePort;
    @Mock
    private CacheInvalidator cacheInvalidator;

    private QuotaService quotaService;

    @BeforeEach
    void setUp() {
        quotaService = new QuotaService(userRepository, cachePort, cacheInvalidator);
    }

    @Test
    void acceptsAggregateSizeEqualToFreshAvailableQuota() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(userWithQuota(100, 60)));

        quotaService.ensureAvailable(USER_ID, 40);
    }

    @Test
    void rejectsAggregateSizeLargerThanFreshAvailableQuota() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(userWithQuota(100, 60)));

        assertThatThrownBy(() -> quotaService.ensureAvailable(USER_ID, 41))
                .isInstanceOf(StorageQuotaExceededException.class);
    }

    @Test
    void rejectsNegativeAggregateSizeWithoutQueryingTheUser() {
        assertThatThrownBy(() -> quotaService.ensureAvailable(USER_ID, -1))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(userRepository, cachePort, cacheInvalidator);
    }

    private static UserEntity userWithQuota(long limitBytes, long usedBytes) {
        var user = new UserEntity(
                USER_ID,
                "quota@example.com",
                "encoded-password",
                "Quota User",
                limitBytes,
                CREATED_AT
        );
        ReflectionTestUtils.setField(user, "storageUsedBytes", usedBytes);
        return user;
    }
}
