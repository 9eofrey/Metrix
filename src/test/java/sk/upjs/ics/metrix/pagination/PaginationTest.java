package sk.upjs.ics.metrix.pagination;

import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.exceptions.BadRequestException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaginationTest {

    @Test
    void pageRequestCalculatesOffsetCorrectly() {
        assertThat(PageRequest.of(1, 20).offset()).isEqualTo(0L);
        assertThat(PageRequest.of(2, 20).offset()).isEqualTo(20L);
        assertThat(PageRequest.of(3, 15).offset()).isEqualTo(30L);
    }

    @Test
    void pageRequestRejectsInvalidArguments() {
        assertThatThrownBy(() -> PageRequest.of(0, 10))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PageRequest.of(1, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PageRequest.of(-2, 10))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void pageCalculatesTotalPagesAndNavigationFlags() {
        var firstPage = new Page<>(List.of("a", "b"), 1, 2, 5);
        assertThat(firstPage.totalPages()).isEqualTo(3);
        assertThat(firstPage.hasPrevious()).isFalse();
        assertThat(firstPage.hasNext()).isTrue();
        assertThat(firstPage.isEmpty()).isFalse();

        var lastPage = new Page<>(List.of("e"), 3, 2, 5);
        assertThat(lastPage.totalPages()).isEqualTo(3);
        assertThat(lastPage.hasPrevious()).isTrue();
        assertThat(lastPage.hasNext()).isFalse();
    }

    @Test
    void emptyPageHasSinglePageAndNoNavigation() {
        var emptyPage = new Page<String>(List.of(), 1, 10, 0);
        assertThat(emptyPage.totalPages()).isEqualTo(1);
        assertThat(emptyPage.hasPrevious()).isFalse();
        assertThat(emptyPage.hasNext()).isFalse();
        assertThat(emptyPage.isEmpty()).isTrue();
    }
}