package uk.aeronuk.notification.repository;

import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;
import uk.aeronuk.notification.model.Notification;

public interface NotificationRepository extends MongoRepository<Notification, ObjectId> {}
