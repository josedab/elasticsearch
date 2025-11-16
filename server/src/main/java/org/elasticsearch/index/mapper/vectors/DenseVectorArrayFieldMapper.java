/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the "Elastic License
 * 2.0", the "GNU Affero General Public License v3.0 only", and the "Server Side
 * Public License v 1"; you may not use this file except in compliance with, at
 * your election, the "Elastic License 2.0", the "GNU Affero General Public
 * License v3.0 only", or the "Server Side Public License, v 1".
 */

package org.elasticsearch.index.mapper.vectors;

import org.apache.lucene.document.Field;
import org.apache.lucene.document.FieldType;
import org.apache.lucene.document.IntField;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.index.VectorEncoding;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.search.MatchNoDocsQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.join.BitSetProducer;
import org.apache.lucene.search.knn.KnnSearchStrategy;
import org.elasticsearch.common.settings.Setting;
import org.elasticsearch.common.xcontent.support.XContentMapValues;
import org.elasticsearch.index.IndexVersion;
import org.elasticsearch.index.fielddata.FieldDataContext;
import org.elasticsearch.index.fielddata.IndexFieldData;
import org.elasticsearch.index.mapper.DocumentParserContext;
import org.elasticsearch.index.mapper.FieldMapper;
import org.elasticsearch.index.mapper.MappedFieldType;
import org.elasticsearch.index.mapper.Mapper;
import org.elasticsearch.index.mapper.MapperBuilderContext;
import org.elasticsearch.index.mapper.MapperParsingException;
import org.elasticsearch.index.mapper.MappingParser;
import org.elasticsearch.index.mapper.SimpleMappedFieldType;
import org.elasticsearch.index.mapper.SourceLoader;
import org.elasticsearch.index.mapper.ValueFetcher;
import org.elasticsearch.index.query.SearchExecutionContext;
import org.elasticsearch.search.DocValueFormat;
import org.elasticsearch.search.aggregations.support.CoreValuesSourceType;
import org.elasticsearch.search.vectors.KnnVectorArrayQuery;
import org.elasticsearch.search.vectors.VectorData;
import org.elasticsearch.xcontent.XContentBuilder;
import org.elasticsearch.xcontent.XContentParser;
import org.elasticsearch.xcontent.XContentParser.Token;

import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static org.elasticsearch.common.xcontent.XContentParserUtils.ensureExpectedToken;
import static org.elasticsearch.index.IndexSettings.INDEX_MAPPING_EXCLUDE_SOURCE_VECTORS_SETTING;
import static org.elasticsearch.index.mapper.FieldMapper.notInMultiFields;

/**
 * A {@link FieldMapper} for indexing an array of dense vectors.
 * Each document can contain multiple vectors, enabling use cases like:
 * - Document chunking (multiple paragraph embeddings)
 * - Multi-modal search (text + image embeddings)
 * - ColBERT-style late interaction models
 */
public class DenseVectorArrayFieldMapper extends FieldMapper {

    public static final String CONTENT_TYPE = "dense_vector_array";
    public static final String VECTOR_COUNT_SUFFIX = "._count";

    private static final int DEFAULT_MAX_VECTORS = 100;

    public static final MappingParser.TypeParser PARSER = new MappingParser.TypeParser(
        (n, c) -> new Builder(
            n,
            c.getIndexSettings().getIndexVersionCreated(),
            INDEX_MAPPING_EXCLUDE_SOURCE_VECTORS_SETTING.get(c.getIndexSettings().getSettings()),
            c.getVectorsFormatProviders()
        ),
        notInMultiFields(CONTENT_TYPE)
    );

    private static DenseVectorArrayFieldMapper toType(FieldMapper in) {
        return (DenseVectorArrayFieldMapper) in;
    }

    public static class Builder extends FieldMapper.Builder {

        private final Parameter<DenseVectorFieldMapper.ElementType> elementType = new Parameter<>(
            "element_type",
            false,
            () -> DenseVectorFieldMapper.ElementType.FLOAT,
            (n, c, o) -> {
                DenseVectorFieldMapper.ElementType elementType = DenseVectorFieldMapper.namesToElementType.get((String) o);
                if (elementType == null) {
                    throw new MapperParsingException(
                        "invalid element_type [" + o + "]; available types are " + DenseVectorFieldMapper.namesToElementType.keySet()
                    );
                }
                return elementType;
            },
            m -> toType(m).fieldType().elementType,
            XContentBuilder::field,
            Objects::toString
        );

        private final Parameter<Integer> dims;
        private final Parameter<Integer> maxVectors;
        private final Parameter<DenseVectorFieldMapper.VectorSimilarity> similarity;
        private final Parameter<VectorAggregation> aggregation;
        private final Parameter<DenseVectorFieldMapper.DenseVectorIndexOptions> indexOptions;
        private final Parameter<Boolean> indexed;
        private final Parameter<Map<String, String>> meta = Parameter.metaParam();

        final IndexVersion indexVersionCreated;
        final boolean isExcludeSourceVectors;
        private final List<VectorsFormatProvider> vectorsFormatProviders;

        public Builder(
            String name,
            IndexVersion indexVersionCreated,
            boolean isExcludeSourceVectors,
            List<VectorsFormatProvider> vectorsFormatProviders
        ) {
            super(name);
            this.indexVersionCreated = indexVersionCreated;
            this.vectorsFormatProviders = vectorsFormatProviders;
            this.isExcludeSourceVectors = isExcludeSourceVectors;

            this.dims = new Parameter<>("dims", true, () -> null, (n, c, o) -> {
                if (o instanceof Integer == false) {
                    throw new MapperParsingException("Property [dims] on field [" + n + "] must be an integer but got [" + o + "]");
                }
                return XContentMapValues.nodeIntegerValue(o);
            }, m -> toType(m).fieldType().dims, XContentBuilder::field, Objects::toString).setSerializerCheck((id, ic, v) -> v != null)
                .setMergeValidator((previous, current, c) -> previous == null || Objects.equals(previous, current))
                .addValidator(dims -> {
                    if (dims == null) {
                        return;
                    }
                    int maxDims = DenseVectorFieldMapper.MAX_DIMS_COUNT;
                    if (dims < 1 || dims > maxDims) {
                        throw new MapperParsingException(
                            "The number of dimensions should be in the range [1, " + maxDims + "] but was [" + dims + "]"
                        );
                    }
                });

            this.maxVectors = new Parameter<>("max_vectors", true, () -> DEFAULT_MAX_VECTORS, (n, c, o) -> {
                if (o instanceof Integer == false) {
                    throw new MapperParsingException(
                        "Property [max_vectors] on field [" + n + "] must be an integer but got [" + o + "]"
                    );
                }
                int value = XContentMapValues.nodeIntegerValue(o);
                if (value < 1) {
                    throw new MapperParsingException("Property [max_vectors] on field [" + n + "] must be positive but was [" + value + "]");
                }
                return value;
            }, m -> toType(m).maxVectors, XContentBuilder::field, Objects::toString);

            this.indexed = Parameter.indexParam(m -> toType(m).fieldType().indexed, true);

            this.similarity = Parameter.enumParam(
                "similarity",
                false,
                m -> toType(m).fieldType().similarity,
                () -> indexed.getValue() ? DenseVectorFieldMapper.VectorSimilarity.COSINE : null,
                DenseVectorFieldMapper.VectorSimilarity.class
            ).acceptsNull().setSerializerCheck((id, ic, v) -> v != null);

            this.aggregation = Parameter.enumParam(
                "aggregation",
                false,
                m -> toType(m).aggregation,
                () -> VectorAggregation.MAX,
                VectorAggregation.class
            );

            this.indexOptions = new Parameter<>(
                "index_options",
                true,
                () -> null,
                (n, c, o) -> o == null ? null : DenseVectorFieldMapper.parseIndexOptions(n, o, indexVersionCreated),
                m -> toType(m).indexOptions,
                (b, n, v) -> {
                    if (v != null) {
                        b.field(n, v);
                    }
                },
                Objects::toString
            ).acceptsNull();
        }

        @Override
        protected Parameter<?>[] getParameters() {
            return new Parameter<?>[] { elementType, dims, maxVectors, indexed, similarity, aggregation, indexOptions, meta };
        }

        @Override
        public DenseVectorArrayFieldMapper build(MapperBuilderContext context) {
            validate();
            return new DenseVectorArrayFieldMapper(
                leafName(),
                new DenseVectorArrayFieldType(
                    context.buildFullName(leafName()),
                    indexVersionCreated,
                    elementType.getValue(),
                    dims.getValue(),
                    maxVectors.getValue(),
                    indexed.getValue(),
                    similarity.getValue(),
                    aggregation.getValue(),
                    meta.getValue()
                ),
                builderParams(this, context),
                maxVectors.getValue(),
                aggregation.getValue(),
                indexOptions.getValue(),
                indexVersionCreated,
                isExcludeSourceVectors,
                vectorsFormatProviders
            );
        }
    }

    /**
     * Aggregation strategy for combining scores from multiple vectors per document
     */
    public enum VectorAggregation {
        /** Maximum similarity across all vectors */
        MAX,
        /** Average similarity across all vectors */
        AVG,
        /** Sum of similarities across all vectors */
        SUM,
        /** Average of top-k similarities */
        TOP_K_AVG;

        @Override
        public String toString() {
            return super.toString().toLowerCase(Locale.ROOT);
        }
    }

    public static class DenseVectorArrayFieldType extends SimpleMappedFieldType {
        private final DenseVectorFieldMapper.ElementType elementType;
        private final Integer dims;
        private final int maxVectors;
        private final boolean indexed;
        private final DenseVectorFieldMapper.VectorSimilarity similarity;
        private final VectorAggregation aggregation;
        private final IndexVersion indexVersionCreated;

        public DenseVectorArrayFieldType(
            String name,
            IndexVersion indexVersionCreated,
            DenseVectorFieldMapper.ElementType elementType,
            Integer dims,
            int maxVectors,
            boolean indexed,
            DenseVectorFieldMapper.VectorSimilarity similarity,
            VectorAggregation aggregation,
            Map<String, String> meta
        ) {
            super(name, indexed, false, indexed == false, null, meta);
            this.indexVersionCreated = indexVersionCreated;
            this.elementType = elementType;
            this.dims = dims;
            this.maxVectors = maxVectors;
            this.indexed = indexed;
            this.similarity = similarity;
            this.aggregation = aggregation;
        }

        @Override
        public String typeName() {
            return CONTENT_TYPE;
        }

        @Override
        public ValueFetcher valueFetcher(SearchExecutionContext context, String format) {
            // TODO: Implement value fetcher
            return null;
        }

        @Override
        public Query termQuery(Object value, SearchExecutionContext context) {
            throw new IllegalArgumentException("Field [" + name() + "] of type [" + typeName() + "] doesn't support term queries");
        }

        @Override
        public IndexFieldData.Builder fielddataBuilder(FieldDataContext fieldDataContext) {
            throw new IllegalArgumentException("Field [" + name() + "] of type [" + typeName() + "] doesn't support field data");
        }

        @Override
        public DocValueFormat docValueFormat(String format, ZoneId timeZone) {
            throw new IllegalArgumentException("Field [" + name() + "] of type [" + typeName() + "] doesn't support doc values");
        }

        public DenseVectorFieldMapper.ElementType getElementType() {
            return elementType;
        }

        public Integer getDims() {
            return dims;
        }

        public DenseVectorFieldMapper.VectorSimilarity getSimilarity() {
            return similarity;
        }

        public VectorAggregation getAggregation() {
            return aggregation;
        }

        public int getMaxVectors() {
            return maxVectors;
        }

        /**
         * Create a KNN query for searching across multiple vectors per document
         */
        public Query createKnnQuery(
            VectorData queryVector,
            int k,
            int numCands,
            int maxVectors,
            VectorAggregation queryAggregation,
            Query filter,
            DenseVectorFieldMapper.FilterHeuristic heuristic
        ) {
            if (indexed == false) {
                throw new IllegalArgumentException(
                    "to perform knn search on field [" + name() + "], its mapping must have [index] set to [true]"
                );
            }
            if (dims == null) {
                return new MatchNoDocsQuery("No data has been indexed for field [" + name() + "]");
            }

            // Use query-time aggregation if specified, otherwise use field-level default
            VectorAggregation effectiveAggregation = queryAggregation != null ? queryAggregation : aggregation;

            // Currently only supporting float vectors
            if (elementType != DenseVectorFieldMapper.ElementType.FLOAT) {
                throw new IllegalArgumentException(
                    "dense_vector_array currently only supports element_type=float, got: " + elementType
                );
            }

            float[] queryVectorArray = queryVector.asFloatVector();
            if (queryVectorArray.length != dims) {
                throw new IllegalArgumentException(
                    "Query vector has " + queryVectorArray.length + " dimensions, but field [" + name() + "] has " + dims + " dimensions"
                );
            }

            KnnSearchStrategy knnSearchStrategy = heuristic != null
                ? heuristic.getKnnSearchStrategy()
                : new KnnSearchStrategy.Hnsw(0);

            return new KnnVectorArrayQuery(
                name(),
                queryVectorArray,
                k,
                numCands,
                maxVectors,
                effectiveAggregation,
                filter,
                knnSearchStrategy
            );
        }
    }

    private final int maxVectors;
    private final VectorAggregation aggregation;
    private final DenseVectorFieldMapper.DenseVectorIndexOptions indexOptions;
    private final IndexVersion indexCreatedVersion;
    private final boolean isExcludeSourceVectors;
    private final List<VectorsFormatProvider> vectorsFormatProviders;

    private DenseVectorArrayFieldMapper(
        String simpleName,
        MappedFieldType mappedFieldType,
        BuilderParams params,
        int maxVectors,
        VectorAggregation aggregation,
        DenseVectorFieldMapper.DenseVectorIndexOptions indexOptions,
        IndexVersion indexCreatedVersion,
        boolean isExcludeSourceVectors,
        List<VectorsFormatProvider> vectorsFormatProviders
    ) {
        super(simpleName, mappedFieldType, params);
        this.maxVectors = maxVectors;
        this.aggregation = aggregation;
        this.indexOptions = indexOptions;
        this.indexCreatedVersion = indexCreatedVersion;
        this.isExcludeSourceVectors = isExcludeSourceVectors;
        this.vectorsFormatProviders = vectorsFormatProviders;
    }

    @Override
    public DenseVectorArrayFieldType fieldType() {
        return (DenseVectorArrayFieldType) super.fieldType();
    }

    @Override
    public boolean parsesArrayValue() {
        return true;
    }

    @Override
    public void parse(DocumentParserContext context) throws IOException {
        if (context.doc().getByKey(fieldType().name()) != null) {
            throw new IllegalArgumentException(
                "Field ["
                    + fullPath()
                    + "] of type ["
                    + typeName()
                    + "] doesn't support indexing multiple values for the same field in the same document"
            );
        }

        if (Token.VALUE_NULL == context.parser().currentToken()) {
            return;
        }

        if (fieldType().dims == null) {
            // Dynamic dimension detection - parse first vector to determine dimensions
            int dims = detectDimensions(context);
            DenseVectorArrayFieldMapper.Builder builder = (Builder) getMergeBuilder();
            builder.dims.setValue(dims);
            Mapper update = builder.build(context.createDynamicMapperBuilderContext());
            context.addDynamicMapper(update);
            return;
        }

        parseVectorArrayAndIndex(context);
    }

    private int detectDimensions(DocumentParserContext context) throws IOException {
        XContentParser parser = context.parser();
        ensureExpectedToken(Token.START_ARRAY, parser.currentToken(), parser);

        Token token = parser.nextToken();
        if (token == Token.END_ARRAY) {
            throw new IllegalArgumentException("Cannot determine dimensions from empty array");
        }

        if (token == Token.START_ARRAY) {
            // Array of arrays - count first inner array
            int dims = 0;
            for (Token t = parser.nextToken(); t != Token.END_ARRAY; t = parser.nextToken()) {
                dims++;
            }
            // Skip rest of outer array
            while (parser.nextToken() != Token.END_ARRAY) {
                parser.skipChildren();
            }
            return dims;
        } else {
            throw new IllegalArgumentException("Expected array of vectors");
        }
    }

    private void parseVectorArrayAndIndex(DocumentParserContext context) throws IOException {
        XContentParser parser = context.parser();
        ensureExpectedToken(Token.START_ARRAY, parser.currentToken(), parser);

        List<float[]> vectors = new ArrayList<>();
        DenseVectorFieldMapper.Element element = getElement();
        int dims = fieldType().dims;

        for (Token token = parser.nextToken(); token != Token.END_ARRAY; token = parser.nextToken()) {
            if (token == Token.START_ARRAY) {
                // Parse individual vector
                float[] vector = parseFloatVector(context, dims);
                vectors.add(vector);

                if (vectors.size() > maxVectors) {
                    throw new IllegalArgumentException(
                        "Document has " + vectors.size() + " vectors, max allowed: " + maxVectors
                    );
                }
            } else {
                throw new IllegalArgumentException(
                    "Expected START_ARRAY but got [" + token + "] when parsing vector array"
                );
            }
        }

        if (vectors.isEmpty()) {
            return;
        }

        // Store vector count for retrieval
        context.doc().addWithKey(fieldType().name(), new IntField(fieldType().name() + VECTOR_COUNT_SUFFIX, vectors.size()));

        // Index each vector with a sub-field name
        if (fieldType().indexed) {
            for (int i = 0; i < vectors.size(); i++) {
                String vectorFieldName = getVectorFieldName(i);
                Field vectorField = createKnnVectorField(vectorFieldName, vectors.get(i));
                context.doc().add(vectorField);
            }
        }

        // Mark that we've indexed this field
        context.doc().addWithKey(fieldType().name(), new IntField(fieldType().name(), 1));
    }

    private float[] parseFloatVector(DocumentParserContext context, int expectedDims) throws IOException {
        XContentParser parser = context.parser();
        List<Float> values = new ArrayList<>();

        for (Token token = parser.nextToken(); token != Token.END_ARRAY; token = parser.nextToken()) {
            if (token == Token.VALUE_NUMBER) {
                values.add(parser.floatValue());
            } else {
                throw new IllegalArgumentException(
                    "Expected VALUE_NUMBER but got [" + token + "] when parsing vector"
                );
            }
        }

        if (values.size() != expectedDims) {
            throw new IllegalArgumentException(
                "Expected vector of dimension [" + expectedDims + "] but got [" + values.size() + "]"
            );
        }

        float[] vector = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            vector[i] = values.get(i);
        }

        return vector;
    }

    private Field createKnnVectorField(String name, float[] vector) {
        VectorSimilarityFunction function = getSimilarityFunction();
        FieldType fieldType = new FieldType();
        fieldType.setVectorAttributes(vector.length, VectorEncoding.FLOAT32, function);
        fieldType.freeze();
        return new KnnFloatVectorField(name, vector, fieldType);
    }

    private VectorSimilarityFunction getSimilarityFunction() {
        if (fieldType().similarity == null) {
            return VectorSimilarityFunction.COSINE;
        }
        return switch (fieldType().similarity) {
            case L2_NORM -> VectorSimilarityFunction.EUCLIDEAN;
            case COSINE -> VectorSimilarityFunction.COSINE;
            case DOT_PRODUCT, MAX_INNER_PRODUCT -> VectorSimilarityFunction.DOT_PRODUCT;
        };
    }

    private String getVectorFieldName(int index) {
        return fieldType().name() + "." + index;
    }

    private DenseVectorFieldMapper.Element getElement() {
        return switch (fieldType().elementType) {
            case FLOAT -> DenseVectorFieldMapper.FLOAT_ELEMENT;
            case BYTE -> DenseVectorFieldMapper.BYTE_ELEMENT;
            case BFLOAT16 -> DenseVectorFieldMapper.BFLOAT16_ELEMENT;
            case BIT -> DenseVectorFieldMapper.BIT_ELEMENT;
        };
    }

    @Override
    protected void parseCreateField(DocumentParserContext context) {
        throw new AssertionError("parse is implemented directly");
    }

    @Override
    protected String contentType() {
        return CONTENT_TYPE;
    }

    @Override
    public FieldMapper.Builder getMergeBuilder() {
        return new Builder(leafName(), indexCreatedVersion, isExcludeSourceVectors, vectorsFormatProviders).init(this);
    }

    @Override
    public SourceLoader.SyntheticFieldLoader syntheticFieldLoader() {
        // TODO: Implement synthetic source support
        return SourceLoader.SyntheticFieldLoader.NOTHING;
    }
}
