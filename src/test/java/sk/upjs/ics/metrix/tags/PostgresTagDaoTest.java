package sk.upjs.ics.metrix.tags;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresTagDaoTest extends AbstractTimescaleContainerTest {

    private TagDao dao;

    @BeforeEach
    void setUp() {
        dao = Factory.INSTANCE.getTagDao();
    }

    @Test
    void createFindAllUpdateAndDeleteTag() {
        var prod = new Tag();
        prod.setName("production");
        prod.setColorHex("#ef4444");

        var db = new Tag();
        db.setName("database");
        db.setColorHex(null);

        var createdProd = dao.create(prod);
        var createdDb = dao.create(db);

        assertThat(createdProd.getId()).isPositive();
        assertThat(createdProd.getColorHex()).isEqualTo("#EF4444");
        assertThat(createdDb.getColorHex()).isEqualTo("#3B82F6");

        assertThat(dao.findAll()).extracting(Tag::getName)
                .containsExactly("database", "production");

        createdProd.setName("prod-critical");
        createdProd.setColorHex("#10b981");
        var updated = dao.update(createdProd);
        assertThat(updated.getName()).isEqualTo("prod-critical");
        assertThat(updated.getColorHex()).isEqualTo("#10B981");

        dao.delete(updated.getId());
        assertThatThrownBy(() -> dao.findById(updated.getId()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectsDuplicateNameAndInvalidHexColor() {
        var tag = new Tag();
        tag.setName("docker-host");
        tag.setColorHex("#0EA5E9");
        dao.create(tag);

        var duplicate = new Tag();
        duplicate.setName("docker-host");
        duplicate.setColorHex("#0EA5E9");
        assertThatThrownBy(() -> dao.create(duplicate))
                .isInstanceOf(ConflictException.class);

        var badColor = new Tag();
        badColor.setName("broken");
        badColor.setColorHex("red");
        assertThatThrownBy(() -> dao.create(badColor))
                .isInstanceOf(BadRequestException.class);
    }
}