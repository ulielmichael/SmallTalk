package mu.smalltalk.Repositories;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import mu.smalltalk.entitis.Message;

@Repository
public interface MessageRepository extends MongoRepository<Message, String> {

    /** Newest messages first, without the file bytes, which are loaded one by one on demand. */
    @Query(value = "{'chatId': ?0}", fields = "{'mediaContent': 0}", sort = "{'time': -1, '_id': -1}")
    List<Message> findLatest(String chatId, Pageable pageable);

    /** One message without its file bytes. */
    @Query(value = "{'_id': ?0}", fields = "{'mediaContent': 0}")
    Optional<Message> findDetails(String id);
}
