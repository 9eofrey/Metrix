package sk.upjs.ics.metrix.locations;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sk.upjs.ics.metrix.AbstractTimescaleContainerTest;
import sk.upjs.ics.metrix.Factory;
import sk.upjs.ics.metrix.exceptions.BadRequestException;
import sk.upjs.ics.metrix.exceptions.ConflictException;
import sk.upjs.ics.metrix.exceptions.NotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresLocationDaoTest extends AbstractTimescaleContainerTest {

    private LocationDao dao;

    @BeforeEach
    void setUp() {
        dao = Factory.INSTANCE.getLocationDao();
    }

    @Test
    void createFindAllAndFindById() {
        assertThat(dao.findAll()).isEmpty();

        var rack = new Location();
        rack.setName("Main Rack");
        rack.setRoomNumber("A-01");
        rack.setDescription("Primary cabinet");

        var office = new Location();
        office.setName("Home Office");
        office.setRoomNumber("B-02");

        var createdRack = dao.create(rack);
        var createdOffice = dao.create(office);

        assertThat(createdRack.getId()).isNotNull().isPositive();
        assertThat(createdRack.getName()).isEqualTo("Main Rack");
        assertThat(createdRack.getRoomNumber()).isEqualTo("A-01");
        assertThat(createdRack.getDescription()).isEqualTo("Primary cabinet");

        var all = dao.findAll();
        assertThat(all).hasSize(2);
        assertThat(all).extracting(Location::getName)
                .containsExactly("Home Office", "Main Rack");
        assertThat(dao.findById(createdOffice.getId()).getName()).isEqualTo("Home Office");
    }

    @Test
    void createRejectsDuplicateNameAndInvalidInput() {
        var loc = new Location();
        loc.setName("Garage Lab");
        dao.create(loc);
        var duplicate = new Location();
        duplicate.setName("Garage Lab");
        assertThatThrownBy(() -> dao.create(duplicate))
                .isInstanceOf(ConflictException.class);
        var blank = new Location();
        blank.setName("   ");
        assertThatThrownBy(() -> dao.create(blank))
                .isInstanceOf(BadRequestException.class);
        var withId = new Location();
        withId.setId(99L);
        withId.setName("Invalid");
        assertThatThrownBy(() -> dao.create(withId))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateAndDeleteLocation() {
        var loc = new Location();
        loc.setName("Old Room");
        loc.setRoomNumber("101");
        var created = dao.create(loc);
        created.setName("Server Room");
        created.setRoomNumber("202");
        created.setDescription("Upgraded cooling");
        var updated = dao.update(created);
        assertThat(updated.getName()).isEqualTo("Server Room");
        assertThat(updated.getRoomNumber()).isEqualTo("202");
        assertThat(updated.getDescription()).isEqualTo("Upgraded cooling");
        dao.delete(created.getId());
        assertThatThrownBy(() -> dao.findById(created.getId()))
                .isInstanceOf(NotFoundException.class);
        dao.delete(-1L);
    }

    @Test
    void updateThrowsNotFoundForMissingId() {
        var missing = new Location();
        missing.setId(9999L);
        missing.setName("Ghost Room");
        assertThatThrownBy(() -> dao.update(missing))
                .isInstanceOf(NotFoundException.class);
    }
}