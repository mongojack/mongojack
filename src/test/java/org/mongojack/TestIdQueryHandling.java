/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.mongojack;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.mongodb.client.model.Updates;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.bson.BsonDocument;
import org.bson.BsonRegularExpression;
import org.bson.BsonString;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Tests the queries MongoJack builds from document IDs.
 *
 * @author Ross Lodge
 */
public class TestIdQueryHandling extends MongoDBTestBase {

    /**
     * Values that MongoDB reads as a condition, not as an ID, when they are placed directly in a query.
     */
    static Stream<Arguments> hostileIds() {
        return Stream.of(
            arguments("map with $gt", Map.of("$gt", "")),
            arguments("map with $ne", Map.of("$ne", "a")),
            arguments("map with $regex", Map.of("$regex", ".*")),
            arguments("document with $gt", new Document("$gt", "")),
            arguments("document with $ne", new Document("$ne", null)),
            arguments("document with $regex", new Document("$regex", ".*")),
            arguments("BSON document with $gt", new BsonDocument("$gt", new BsonString(""))),
            arguments("BSON document with $ne", new BsonDocument("$ne", new BsonString("a"))),
            arguments("BSON document with $regex", new BsonDocument("$regex", new BsonString(".*"))),
            arguments("document with a later $ key", new Document("a", 1).append("$gt", 2)),
            arguments("pattern", Pattern.compile(".*")),
            arguments("BSON regular expression", new BsonRegularExpression(".*"))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hostileIds")
    public void byIdOperationsMatchNothingForAHostileId(String description, Object hostileId) {
        assertMatchesNothing(seededStringIdCollection(), new StringIdItem(null, "replacement"), hostileId);

        JacksonMongoCollection<AnyIdItem> anyId = getCollection(AnyIdItem.class);
        anyId.insert(new AnyIdItem("a", "first"), new AnyIdItem(7, "second"));
        assertMatchesNothing(anyId, new AnyIdItem(null, "replacement"), hostileId);

        JacksonMongoCollection<HexIdItem> hexId = getCollection(HexIdItem.class);
        hexId.insert(new HexIdItem(new org.bson.types.ObjectId().toHexString(), "first"));
        assertMatchesNothing(hexId, new HexIdItem(null, "replacement"), hostileId);

        JacksonMongoCollection<EmbeddedIdItem> embeddedId = getCollection(EmbeddedIdItem.class);
        embeddedId.insert(new EmbeddedIdItem(new Key("k", 1), "first"));
        assertMatchesNothing(embeddedId, new EmbeddedIdItem(null, "replacement"), hostileId);

        JacksonMongoCollection<Document> documents = getCollection(Document.class);
        documents.insertOne(new Document("_id", "a").append("name", "first"));
        assertMatchesNothing(documents, new Document("name", "replacement"), hostileId);
    }

    @Test
    public void createIdQueryMatchesEveryIdWhenGivenSeveral() {
        JacksonMongoCollection<StringIdItem> coll = seededStringIdCollection();

        assertThat(idsMatching(coll, coll.createIdQuery("a", "b"))).containsExactlyInAnyOrder("a", "b");
        assertThat(idsMatching(coll, coll.createIdQuery("a", "b", "c"))).containsExactlyInAnyOrder("a", "b", "c");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hostileIds")
    public void multipleIdQueriesRejectAHostileId(String description, Object hostileId) {
        assertRejected(getCollection(StringIdItem.class), "a", hostileId);
        assertRejected(getCollection(AnyIdItem.class), 7, hostileId);
        assertRejected(getCollection(HexIdItem.class), new org.bson.types.ObjectId().toHexString(), hostileId);
        assertRejected(getCollection(EmbeddedIdItem.class), new Key("k", 1), hostileId);
        assertRejected(getCollection(Document.class), "a", hostileId);
    }

    @Test
    public void multipleIdQueriesTreatNestedOperatorsAsData() {
        JacksonMongoCollection<StringIdItem> coll = seededStringIdCollection();

        Bson query = coll.createIdInQuery(List.of(new Document("a", new Document("$gt", "")), "b"));

        assertThat(idsMatching(coll, query)).containsExactly("b");
    }

    @Test
    public void stringIdsKeepWorking() {
        assertByIdOperationsWork(StringIdItem.class, new StringIdItem("a", null), "a");
    }

    @Test
    public void objectIdsKeepWorking() {
        org.bson.types.ObjectId id = new org.bson.types.ObjectId();
        ObjectIdItem item = new ObjectIdItem();
        item._id = id;
        assertByIdOperationsWork(ObjectIdItem.class, item, id);
    }

    @Test
    public void annotatedStringObjectIdsKeepWorking() {
        String id = new org.bson.types.ObjectId().toHexString();
        assertByIdOperationsWork(HexIdItem.class, new HexIdItem(id, null), id);
    }

    @Test
    public void annotatedByteArrayObjectIdsKeepWorking() {
        byte[] id = new org.bson.types.ObjectId().toByteArray();
        BytesIdItem item = new BytesIdItem();
        item._id = id;
        assertByIdOperationsWork(BytesIdItem.class, item, id);
    }

    @Test
    public void integerIdsKeepWorking() {
        IntegerIdItem item = new IntegerIdItem();
        item._id = 7;
        assertByIdOperationsWork(IntegerIdItem.class, item, 7);
    }

    @Test
    public void longIdsKeepWorking() {
        LongIdItem item = new LongIdItem();
        item._id = 7_000_000_000L;
        assertByIdOperationsWork(LongIdItem.class, item, 7_000_000_000L);
    }

    @Test
    public void doubleIdsKeepWorking() {
        DoubleIdItem item = new DoubleIdItem();
        item._id = 12.5;
        assertByIdOperationsWork(DoubleIdItem.class, item, 12.5);
    }

    @Test
    public void uuidIdsKeepWorking() {
        UUID id = UUID.randomUUID();
        UuidIdItem item = new UuidIdItem();
        item._id = id;
        assertByIdOperationsWork(UuidIdItem.class, item, id);
    }

    @Test
    public void embeddedDocumentIdsKeepWorking() {
        assertByIdOperationsWork(EmbeddedIdItem.class, new EmbeddedIdItem(new Key("k", 1), null), new Key("k", 1));
    }

    @Test
    public void idsWithACustomSerializerKeepWorking() {
        PrefixedIdItem item = new PrefixedIdItem();
        item._id = "a";
        assertByIdOperationsWork(PrefixedIdItem.class, item, "a");
    }

    private <T> void assertMatchesNothing(JacksonMongoCollection<T> coll, T replacement, Object hostileId) {
        List<Document> before = storedDocuments(coll);

        assertThat(coll.findOneById(hostileId)).isNull();
        assertThat(coll.find(coll.createIdQuery(hostileId)).first()).isNull();
        assertThat(coll.updateById(hostileId, Updates.set("name", "changed")).getMatchedCount()).isZero();
        assertThat(coll.replaceOneById(hostileId, replacement).getMatchedCount()).isZero();
        assertThat(coll.removeById(hostileId).getDeletedCount()).isZero();

        assertThat(storedDocuments(coll)).isEqualTo(before);
    }

    private void assertRejected(JacksonMongoCollection<?> coll, Object validId, Object hostileId) {
        List<ThrowingCallable> queries = List.of(
            () -> coll.createIdInQuery(List.of(hostileId)),
            () -> coll.createIdInQuery(List.of(validId, hostileId)),
            () -> coll.createIdQuery(validId, hostileId),
            () -> coll.createIdQuery(hostileId, validId)
        );

        for (ThrowingCallable query : queries) {
            assertThatThrownBy(query)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An ID must not be a regular expression or contain query operators");
        }
    }

    private <T extends Named> void assertByIdOperationsWork(Class<T> type, T item, Object id) {
        JacksonMongoCollection<T> coll = getCollection(type);

        item.name = "inserted";
        coll.save(item);
        assertThat(coll.findOneById(id).name).isEqualTo("inserted");
        assertThat(coll.find(coll.createIdInQuery(List.of(id))).into(new ArrayList<>())).hasSize(1);

        assertThat(coll.updateById(id, Updates.set("name", "updated")).getMatchedCount()).isEqualTo(1);
        assertThat(coll.findOneById(id).name).isEqualTo("updated");

        item.name = "saved";
        coll.save(item);
        assertThat(coll.findOneById(id).name).isEqualTo("saved");

        item.name = "replaced";
        assertThat(coll.replaceOneById(id, item).getMatchedCount()).isEqualTo(1);
        assertThat(coll.findOneById(id).name).isEqualTo("replaced");
        assertThat(coll.countDocuments()).isEqualTo(1);

        assertThat(coll.removeById(id).getDeletedCount()).isEqualTo(1);
        assertThat(coll.countDocuments()).isZero();
    }

    private List<Document> storedDocuments(JacksonMongoCollection<?> coll) {
        return getUnderlyingCollection(coll).find().into(new ArrayList<>());
    }

    private JacksonMongoCollection<StringIdItem> seededStringIdCollection() {
        JacksonMongoCollection<StringIdItem> coll = getCollection(StringIdItem.class);
        coll.insert(new StringIdItem("a", "first"), new StringIdItem("b", "second"), new StringIdItem("c", "third"));
        return coll;
    }

    private List<String> idsMatching(JacksonMongoCollection<StringIdItem> coll, Bson query) {
        return coll.find(query).map(item -> item._id).into(new ArrayList<>());
    }

    public static class Named {
        public String name;
    }

    public static class StringIdItem extends Named {
        public String _id;

        public StringIdItem() {
        }

        public StringIdItem(String id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    public static class AnyIdItem extends Named {
        public Object _id;

        public AnyIdItem() {
        }

        public AnyIdItem(Object id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    public static class HexIdItem extends Named {
        @ObjectId
        public String _id;

        public HexIdItem() {
        }

        public HexIdItem(String id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    public static class ObjectIdItem extends Named {
        public org.bson.types.ObjectId _id;
    }

    public static class BytesIdItem extends Named {
        @ObjectId
        public byte[] _id;
    }

    public static class IntegerIdItem extends Named {
        public Integer _id;
    }

    public static class LongIdItem extends Named {
        public Long _id;
    }

    public static class DoubleIdItem extends Named {
        public Double _id;
    }

    public static class UuidIdItem extends Named {
        public UUID _id;
    }

    public static class Key {
        public String code;
        public int number;

        public Key() {
        }

        public Key(String code, int number) {
            this.code = code;
            this.number = number;
        }
    }

    public static class EmbeddedIdItem extends Named {
        public Key _id;

        public EmbeddedIdItem() {
        }

        public EmbeddedIdItem(Key id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    public static class PrefixedIdItem extends Named {
        @JsonSerialize(using = PrefixSerializer.class)
        @JsonDeserialize(using = PrefixDeserializer.class)
        public String _id;
    }

    public static class PrefixSerializer extends JsonSerializer<String> {
        @Override
        public void serialize(String value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            generator.writeString("id:" + value);
        }
    }

    public static class PrefixDeserializer extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            return parser.getText().substring("id:".length());
        }
    }

}
