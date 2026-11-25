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
import org.bson.BsonDocument;
import org.bson.BsonRegularExpression;
import org.bson.BsonString;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;

/**
 * Tests the queries MongoJack builds from document IDs.
 *
 * @author Ross Lodge
 */
@RunWith(Enclosed.class)
public class TestIdQueryHandling {

    /**
     * Values that MongoDB reads as a condition, not as an ID, when they are placed directly in a query.
     */
    @RunWith(Parameterized.class)
    public static class HostileIds extends MongoDBTestBase {

        @Parameterized.Parameters(name = "{0}")
        public static Collection<Object[]> hostileIds() {
            return Arrays.asList(new Object[][] {
                {"map with $gt", Collections.singletonMap("$gt", "")},
                {"map with $ne", Collections.singletonMap("$ne", "a")},
                {"map with $regex", Collections.singletonMap("$regex", ".*")},
                {"document with $gt", new Document("$gt", "")},
                {"document with $ne", new Document("$ne", null)},
                {"document with $regex", new Document("$regex", ".*")},
                {"BSON document with $gt", new BsonDocument("$gt", new BsonString(""))},
                {"BSON document with $ne", new BsonDocument("$ne", new BsonString("a"))},
                {"BSON document with $regex", new BsonDocument("$regex", new BsonString(".*"))},
                {"document with a later $ key", new Document("a", 1).append("$gt", 2)},
                {"pattern", Pattern.compile(".*")},
                {"BSON regular expression", new BsonRegularExpression(".*")}
            });
        }

        private final Object hostileId;

        public HostileIds(String description, Object hostileId) {
            this.hostileId = hostileId;
        }

        @Test
        public void byIdOperationsMatchNothing() {
            JacksonMongoCollection<StringIdItem> stringId = getCollection(StringIdItem.class);
            stringId.insert(new StringIdItem("a", "first"), new StringIdItem("b", "second"), new StringIdItem("c", "third"));
            assertMatchesNothing(stringId, new StringIdItem(null, "replacement"));

            JacksonMongoCollection<AnyIdItem> anyId = getCollection(AnyIdItem.class);
            anyId.insert(new AnyIdItem("a", "first"), new AnyIdItem(7, "second"));
            assertMatchesNothing(anyId, new AnyIdItem(null, "replacement"));

            JacksonMongoCollection<HexIdItem> hexId = getCollection(HexIdItem.class);
            hexId.insert(new HexIdItem(new org.bson.types.ObjectId().toHexString(), "first"));
            assertMatchesNothing(hexId, new HexIdItem(null, "replacement"));

            JacksonMongoCollection<EmbeddedIdItem> embeddedId = getCollection(EmbeddedIdItem.class);
            embeddedId.insert(new EmbeddedIdItem(new Key("k", 1), "first"));
            assertMatchesNothing(embeddedId, new EmbeddedIdItem(null, "replacement"));

            JacksonMongoCollection<Document> documents = getCollection(Document.class);
            documents.insertOne(new Document("_id", "a").append("name", "first"));
            assertMatchesNothing(documents, new Document("name", "replacement"));
        }

        @Test
        public void multipleIdQueriesRejectIt() {
            assertRejected(getCollection(StringIdItem.class), "a");
            assertRejected(getCollection(AnyIdItem.class), 7);
            assertRejected(getCollection(HexIdItem.class), new org.bson.types.ObjectId().toHexString());
            assertRejected(getCollection(EmbeddedIdItem.class), new Key("k", 1));
            assertRejected(getCollection(Document.class), "a");
        }

        private <T> void assertMatchesNothing(JacksonMongoCollection<T> coll, T replacement) {
            List<Document> before = storedDocuments(coll);

            assertThat(coll.findOneById(hostileId), nullValue());
            assertThat(coll.find(coll.createIdQuery(hostileId)).first(), nullValue());
            assertThat(coll.updateById(hostileId, Updates.set("name", "changed")).getMatchedCount(), equalTo(0L));
            assertThat(coll.replaceOneById(hostileId, replacement).getMatchedCount(), equalTo(0L));
            assertThat(coll.removeById(hostileId).getDeletedCount(), equalTo(0L));

            assertThat(storedDocuments(coll), equalTo(before));
        }

        private void assertRejected(final JacksonMongoCollection<?> coll, final Object validId) {
            List<ThrowingRunnable> queries = Arrays.asList(
                () -> coll.createIdInQuery(Collections.singletonList(hostileId)),
                () -> coll.createIdInQuery(Arrays.asList(validId, hostileId)),
                () -> coll.createIdQuery(validId, hostileId),
                () -> coll.createIdQuery(hostileId, validId)
            );

            for (ThrowingRunnable query : queries) {
                IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, query);
                assertThat(thrown.getMessage(), equalTo("An ID must not be a regular expression or contain query operators"));
            }
        }

        private List<Document> storedDocuments(JacksonMongoCollection<?> coll) {
            return getUnderlyingCollection(coll).find().into(new ArrayList<Document>());
        }

    }

    /**
     * Ordinary IDs, which must behave as they always have.
     */
    public static class OrdinaryIds extends MongoDBTestBase {

        @Test
        public void createIdQueryMatchesEveryIdWhenGivenSeveral() {
            JacksonMongoCollection<StringIdItem> coll = seededStringIdCollection();

            assertThat(idsMatching(coll, coll.createIdQuery("a", "b")), containsInAnyOrder("a", "b"));
            assertThat(idsMatching(coll, coll.createIdQuery("a", "b", "c")), containsInAnyOrder("a", "b", "c"));
        }

        @Test
        public void multipleIdQueriesTreatNestedOperatorsAsData() {
            JacksonMongoCollection<StringIdItem> coll = seededStringIdCollection();

            Bson query = coll.createIdInQuery(Arrays.asList(new Document("a", new Document("$gt", "")), "b"));

            assertThat(idsMatching(coll, query), contains("b"));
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

        private <T extends Named> void assertByIdOperationsWork(Class<T> type, T item, Object id) {
            JacksonMongoCollection<T> coll = getCollection(type);

            item.name = "inserted";
            coll.save(item);
            assertThat(coll.findOneById(id).name, equalTo("inserted"));
            List<T> found = coll.find(coll.createIdInQuery(Collections.singletonList(id))).into(new ArrayList<T>());
            assertThat(found, hasSize(1));

            assertThat(coll.updateById(id, Updates.set("name", "updated")).getMatchedCount(), equalTo(1L));
            assertThat(coll.findOneById(id).name, equalTo("updated"));

            item.name = "saved";
            coll.save(item);
            assertThat(coll.findOneById(id).name, equalTo("saved"));

            item.name = "replaced";
            assertThat(coll.replaceOneById(id, item).getMatchedCount(), equalTo(1L));
            assertThat(coll.findOneById(id).name, equalTo("replaced"));
            assertThat(coll.countDocuments(), equalTo(1L));

            assertThat(coll.removeById(id).getDeletedCount(), equalTo(1L));
            assertThat(coll.countDocuments(), equalTo(0L));
        }

        private JacksonMongoCollection<StringIdItem> seededStringIdCollection() {
            JacksonMongoCollection<StringIdItem> coll = getCollection(StringIdItem.class);
            coll.insert(new StringIdItem("a", "first"), new StringIdItem("b", "second"), new StringIdItem("c", "third"));
            return coll;
        }

        private List<String> idsMatching(JacksonMongoCollection<StringIdItem> coll, Bson query) {
            return coll.find(query).map(item -> item._id).into(new ArrayList<String>());
        }

    }

    // The model classes are not public, so that the Enclosed runner does not treat them as tests.

    static class Named {
        public String name;
    }

    static class StringIdItem extends Named {
        public String _id;

        public StringIdItem() {
        }

        public StringIdItem(String id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    static class AnyIdItem extends Named {
        public Object _id;

        public AnyIdItem() {
        }

        public AnyIdItem(Object id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    static class HexIdItem extends Named {
        @ObjectId
        public String _id;

        public HexIdItem() {
        }

        public HexIdItem(String id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    static class ObjectIdItem extends Named {
        public org.bson.types.ObjectId _id;
    }

    static class BytesIdItem extends Named {
        @ObjectId
        public byte[] _id;
    }

    static class IntegerIdItem extends Named {
        public Integer _id;
    }

    static class LongIdItem extends Named {
        public Long _id;
    }

    static class DoubleIdItem extends Named {
        public Double _id;
    }

    static class UuidIdItem extends Named {
        public UUID _id;
    }

    static class Key {
        public String code;
        public int number;

        public Key() {
        }

        public Key(String code, int number) {
            this.code = code;
            this.number = number;
        }
    }

    static class EmbeddedIdItem extends Named {
        public Key _id;

        public EmbeddedIdItem() {
        }

        public EmbeddedIdItem(Key id, String name) {
            this._id = id;
            this.name = name;
        }
    }

    static class PrefixedIdItem extends Named {
        @JsonSerialize(using = PrefixSerializer.class)
        @JsonDeserialize(using = PrefixDeserializer.class)
        public String _id;
    }

    static class PrefixSerializer extends JsonSerializer<String> {
        @Override
        public void serialize(String value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            generator.writeString("id:" + value);
        }
    }

    static class PrefixDeserializer extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            return parser.getText().substring("id:".length());
        }
    }

}
