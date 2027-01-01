package mu.smalltalk.Repositories;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import mu.smalltalk.entitis.Group;

@Repository
public interface GroupRepository extends MongoRepository<Group, String> {

    List<Group> findByUsersContaining(String userId);
}
