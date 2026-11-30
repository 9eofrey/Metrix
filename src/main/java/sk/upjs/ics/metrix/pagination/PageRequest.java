package sk.upjs.ics.metrix.pagination;
import sk.upjs.ics.metrix.exceptions.BadRequestException;

// request for specific page
public record PageRequest(int pageNumber, int pageSize) {

    public static final int DEFAULT_PAGE_NUMBER = 1;
    public static final int DEFAULT_PAGE_SIZE = 20;

    public PageRequest {
        if (pageNumber < 1) {
            throw new BadRequestException("Page number must be at least 1");
        }
        if (pageSize < 1) {
            throw new BadRequestException("Page size must be at least 1");
        }
    }

    public static PageRequest of(int pageNumber, int pageSize) {
        return new PageRequest(pageNumber, pageSize);
    }

    public static PageRequest defaultPage() {
        return new PageRequest(DEFAULT_PAGE_NUMBER, DEFAULT_PAGE_SIZE);
    }

    //calculates SQL Offset for request OFFSET? LIMIT?

    public long offset() {
        return (long) (pageNumber - 1) * pageSize;
    }
}
