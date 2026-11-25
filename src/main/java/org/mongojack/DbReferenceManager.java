package org.mongojack;

import tools.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import org.bson.UuidRepresentation;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class DbReferenceManager {

    /*
     * References name their database and collection, so the number of distinct collections asked for has no natural
     * limit.
     */
    private static final int MAX_CREATED_COLLECTIONS = 1_000;

    private final Map<JacksonCollectionKey<?>, JacksonMongoCollection<?>> registeredCollections = new ConcurrentHashMap<>();
    private final Map<JacksonCollectionKey<?>, JacksonMongoCollection<?>> createdCollections = new ConcurrentHashMap<>();

    private final MongoClient mongoClient;
    private final ObjectMapper objectMapper;
    private final String defaultDatabaseName;
    private final UuidRepresentation uuidRepresentation;

    public DbReferenceManager(
        final MongoClient mongoClient,
        final ObjectMapper objectMapper,
        final String defaultDatabaseName,
        final UuidRepresentation uuidRepresentation
    ) {
        this.mongoClient = mongoClient;
        this.objectMapper = objectMapper;
        this.defaultDatabaseName = defaultDatabaseName;
        this.uuidRepresentation = uuidRepresentation;
    }

    public DbReferenceManager(
        final MongoClient mongoClient,
        final String defaultDatabaseName,
        final UuidRepresentation uuidRepresentation
    ) {
        this(mongoClient, null, defaultDatabaseName, uuidRepresentation);
    }

    /**
     * Get a collection for loading a reference of the given type
     *
     * @param databaseName   Name of the DB that holds the collection
     * @param collectionName The name of the collection
     * @param valueClass     The type of the values in the collection
     * @param <CT>           The type of the values in the collection
     * @return The collection
     */
    @SuppressWarnings("unused")
    public <CT> JacksonMongoCollection<CT> getReferenceCollection(
        String databaseName, String collectionName, Class<CT> valueClass
    ) {
        return getReferenceCollection(new JacksonCollectionKey<>(databaseName, collectionName, valueClass));
    }

    /**
     * Get a collection for loading a reference of the given type. A registered collection is returned if there is one.
     * Otherwise a collection is created. Up to 1,000 created collections are kept for reuse; after that, each call for
     * another collection creates a new one.
     *
     * @param collectionKey The key for the collection. A key without a database name refers to the default database.
     * @param <CT>          The type of values in the collection
     * @return The collection
     */
    @SuppressWarnings("unchecked")
    public <CT> JacksonMongoCollection<CT> getReferenceCollection(
        JacksonCollectionKey<CT> collectionKey
    ) {
        final JacksonCollectionKey<CT> key = withDatabaseName(collectionKey);
        JacksonMongoCollection<?> collection = registeredCollections.get(key);
        if (collection == null) {
            collection = createdCollections.get(key);
        }
        if (collection == null) {
            collection = createAndCache(key);
        }
        return (JacksonMongoCollection<CT>) collection;
    }

    private <CT> JacksonCollectionKey<CT> withDatabaseName(JacksonCollectionKey<CT> key) {
        final String databaseName = Optional.ofNullable(key.getDatabaseName()).orElse(defaultDatabaseName);
        return new JacksonCollectionKey<>(databaseName, key.getCollectionName(), key.getValueType());
    }

    private <CT> JacksonMongoCollection<?> createAndCache(JacksonCollectionKey<CT> key) {
        final JacksonMongoCollection<CT> created = JacksonMongoCollection.builder()
            .withObjectMapper(objectMapper)
            .build(
                (MongoCollection<CT>) mongoClient.getDatabase(key.getDatabaseName()).getCollection(key.getCollectionName())
                    .withDocumentClass(key.getValueType()),
                key.getValueType(),
                uuidRepresentation
            );
        // Concurrent calls can exceed the limit by a few entries, which is harmless.
        if (createdCollections.size() >= MAX_CREATED_COLLECTIONS) {
            return created;
        }
        final JacksonMongoCollection<?> earlier = createdCollections.putIfAbsent(key, created);
        return earlier != null ? earlier : created;
    }

    /**
     * Fetches the underlying value for a single DBRef. The referenced id is only ever a value: an id that is a regular
     * expression or contains query operators finds nothing.
     *
     * @param ref  The reference
     * @param <R>  The type the  ref points to.
     * @param <RK> The type of ID the ref points to
     * @return A ref, or null if the underlying value is nto found
     */
    public <R, RK> R fetch(DBRef<R, RK> ref) {
        return fetch(ref, null);
    }

    /**
     * Fetches the underlying value for a single DBRef. The referenced id is only ever a value: an id that is a regular
     * expression or contains query operators finds nothing.
     *
     * @param ref    The reference
     * @param <R>    The type the  ref points to.
     * @param <RK>   The type of ID the ref points to
     * @param fields A Bson representing the projection to be used.
     * @return A ref, or null if the underlying value is nto found
     */
    public <R, RK> R fetch(DBRef<R, RK> ref, Bson fields) {
        final JacksonMongoCollection<R> collection = getReferenceCollection(ref.getCollectionKey());
        return collection.find(collection.createIdQuery(ref.getId())).projection(fields).first();
    }

    /**
     * Fetch a refs of dbrefs. This is more efficient than fetching one at
     * a time.
     * <p>
     * Throws {@link IllegalArgumentException} if a referenced id is a regular expression or contains query operators.
     *
     * @param refs the refs to fetch
     * @param <R>  The type of the reference
     * @param <RK> The identifier type
     * @return The refs of referenced objcets
     */
    public <R, RK> List<R> fetch(
        Collection<DBRef<R, RK>> refs
    ) {
        return fetch(refs, null);
    }

    /**
     * Fetch a refs of dbrefs. This is more efficient than fetching one at
     * a time.
     * <p>
     * Throws {@link IllegalArgumentException} if a referenced id is a regular expression or contains query operators.
     *
     * @param refs   the refs to fetch
     * @param fields The fields to retrieve for each of the documents
     * @param <R>    The type of the reference
     * @param <RK>   The identifier type
     * @return The refs of referenced objects
     */
    @SuppressWarnings("unchecked")
    public <R, RK> List<R> fetch(
        Collection<org.mongojack.DBRef<R, RK>> refs,
        Bson fields
    ) {
        final Map<JacksonCollectionKey<?>, List<RK>> groupedIdentifiers = refs.stream()
            .collect(Collectors.groupingBy(org.mongojack.DBRef::getCollectionKey, Collectors.mapping(DBRef::getId, Collectors.toList())));

        return (List<R>) groupedIdentifiers.entrySet().stream()
            .map((entry) -> {
                final JacksonMongoCollection<?> collection = getReferenceCollection(entry.getKey());
                return collection.find(collection.createIdInQuery(entry.getValue())).projection(fields).into(new ArrayList<>());
            })
            .flatMap(List::stream)
            .collect(Collectors.toList());
    }

    /**
     * Register a collection so that it will be used (as opposed to an internally built one) when retrieving references.
     * It is used for references that name its database and, if it is in the default database, for references that name no
     * database.
     *
     * @param collection The collection to register
     */
    @SuppressWarnings("unused")
    public void registerCollection(JacksonMongoCollection<?> collection) {
        registeredCollections.put(collection.getCollectionKey(), collection);
        createdCollections.remove(collection.getCollectionKey());
    }

}
