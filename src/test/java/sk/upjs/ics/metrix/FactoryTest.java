package sk.upjs.ics.metrix;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactoryTest {

    @Test
    void appendsStringTypeParamWhenUrlHasNoQuery() {
        String url = Factory.ensureStringTypeUnspecified("jdbc:postgresql://localhost:5432/metrix");
        assertThat(url).isEqualTo("jdbc:postgresql://localhost:5432/metrix?stringtype=unspecified");
    }

    @Test
    void appendsStringTypeParamWithAmpersandWhenUrlAlreadyHasQuery() {
        String url = Factory.ensureStringTypeUnspecified("jdbc:postgresql://localhost:5432/metrix?ssl=false");
        assertThat(url).isEqualTo("jdbc:postgresql://localhost:5432/metrix?ssl=false&stringtype=unspecified");
    }

    @Test
    void keepsUrlUnchangedWhenStringTypeAlreadyPresent() {
        String original = "jdbc:postgresql://localhost:5432/metrix?stringtype=unspecified";
        assertThat(Factory.ensureStringTypeUnspecified(original)).isEqualTo(original);
    }

    @Test
    void rejectsNullOrBlankUrl() {
        assertThatThrownBy(() -> Factory.ensureStringTypeUnspecified(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> Factory.ensureStringTypeUnspecified("   "))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shutdownIsSafeWhenPoolWasNeverInitialized() {
        assertThatCode(Factory.INSTANCE::shutdown).doesNotThrowAnyException();
    }
}