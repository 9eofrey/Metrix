package sk.upjs.ics.metrix.pagination;

import java.util.List;

// data class for Page from a database
public record Page<T>(
        List<T> content,
        int pageNumber,
        int pageSize,
        long totalCount
) {
    public Page {
        content = content == null ? List.of() : List.copyOf(content);
        if (pageNumber < 1) {
            throw new IllegalArgumentException("Page number must be at least 1");
        }
        if (pageSize < 1) {
            throw new IllegalArgumentException("Page size must be at least 1");
        }
        if (totalCount < 0) {
            throw new IllegalArgumentException("Total count cannot be negative");
        }
    }

    public int totalPages() {
        if (totalCount == 0) {
            return 1;
        }
        return (int) Math.ceil((double) totalCount / pageSize);
    }

    public boolean hasNext() {
        return pageNumber < totalPages();
    }

    public boolean hasPrevious() {
        return pageNumber > 1;
    }

    public boolean isEmpty() {
        return content.isEmpty();
    }
}