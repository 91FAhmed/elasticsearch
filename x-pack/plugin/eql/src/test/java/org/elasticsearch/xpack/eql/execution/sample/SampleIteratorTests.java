/*
 * Copyright Elasticsearch B.V. and/or licensed to Elasticsearch B.V. under one
 * or more contributor license agreements. Licensed under the Elastic License
 * 2.0; you may not use this file except in compliance with the Elastic License
 * 2.0.
 */

package org.elasticsearch.xpack.eql.execution.sample;

import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.search.SearchHit;
import org.elasticsearch.search.SearchShardTarget;
import org.elasticsearch.test.ESTestCase;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.elasticsearch.xpack.eql.execution.sample.SampleIterator.matchSamples;

public class SampleIteratorTests extends ESTestCase {

    private final List<SearchHit> pooledHitsToRelease = new ArrayList<>();

    @After
    public void releasePooledSearchHits() {
        for (SearchHit h : pooledHitsToRelease) {
            h.decRef();
        }
        pooledHitsToRelease.clear();
    }

    public void testMatchSamples() {
        assertEquals(
            List.of(asSearchHitsList(2, 1, 3)),
            matchSamples(asList(asSearchHitsList(1, 1, 2), asSearchHitsList(1, 1, 1), asSearchHitsList(1, 1, 3)), 3, 1)
        );
        assertEquals(
            List.of(asSearchHitsList(1, 4, 5)),
            matchSamples(asList(asSearchHitsList(1, 2, 3), asSearchHitsList(4, 5), asSearchHitsList(4, 5, 3)), 3, 1)
        );
        assertEquals(
            List.of(asSearchHitsList(1, 2, 3)),
            matchSamples(asList(asSearchHitsList(1), asSearchHitsList(2), asSearchHitsList(3)), 3, 1)
        );
        assertTrue(matchSamples(asList(asSearchHitsList(3), asSearchHitsList(3), asSearchHitsList(3)), 3, 1).isEmpty());
        assertTrue(matchSamples(asList(asSearchHitsList(1), asSearchHitsList(1), asSearchHitsList(3)), 3, 1).isEmpty());
        assertTrue(matchSamples(asList(asSearchHitsList(1), asSearchHitsList(3), asSearchHitsList(3)), 3, 1).isEmpty());
        assertTrue(matchSamples(asList(asSearchHitsList(1, 1, 1), asSearchHitsList(1, 1, 1), asSearchHitsList(1, 1, 3)), 3, 1).isEmpty());
        assertTrue(matchSamples(asList(asSearchHitsList(1), asSearchHitsList(2)), 3, 1).isEmpty());

        // multiple matches per key
        List<List<SearchHit>> combinations = List.of(
            asSearchHitsList(1, 3, 4),
            asSearchHitsList(1, 4, 3),
            asSearchHitsList(2, 1, 3),
            asSearchHitsList(2, 1, 4),
            asSearchHitsList(2, 3, 1),
            asSearchHitsList(2, 3, 4),
            asSearchHitsList(2, 4, 1),
            asSearchHitsList(2, 4, 3),
            asSearchHitsList(3, 1, 4),
            asSearchHitsList(3, 4, 1)
        );
        for (int i = 1; i <= combinations.size(); i++) {
            assertEquals(
                combinations.subList(0, i),
                matchSamples(asList(asSearchHitsList(1, 2, 3), asSearchHitsList(1, 3, 4), asSearchHitsList(1, 3, 4)), 3, i)
            );
        }
        assertEquals(
            combinations,
            matchSamples(
                asList(asSearchHitsList(1, 2, 3), asSearchHitsList(1, 3, 4), asSearchHitsList(1, 3, 4)),
                3,
                combinations.size() + 1
            )
        );

    }

    public void testMatchSamplesSameDocServedByDifferentNodes() {
        ShardId shard = new ShardId("logs", "index-uuid-1", 0);
        SearchHit doc1Node1 = searchHit(1, "doc1", new SearchShardTarget("node1", shard, null));
        SearchHit doc1Node1Copy = searchHit(1, "doc1", new SearchShardTarget("node1", shard, null));
        SearchHit doc1Node2 = searchHit(1, "doc1", new SearchShardTarget("node2", shard, null));
        SearchHit doc2Node2 = searchHit(2, "doc2", new SearchShardTarget("node2", shard, null));

        // Same-node control
        assertTrue(matchSamples(List.of(List.of(doc1Node1), List.of(doc1Node1Copy)), 2, 1).isEmpty());
        // Relocated shard across stages must not match the same document twice
        assertTrue(matchSamples(List.of(List.of(doc1Node1), List.of(doc1Node2)), 2, 1).isEmpty());
        // Remote cluster alias with relocated shard
        SearchHit remoteDoc1Node1 = searchHit(1, "doc1", new SearchShardTarget("node1", shard, "remote1"));
        SearchHit remoteDoc1Node2 = searchHit(1, "doc1", new SearchShardTarget("node2", shard, "remote1"));
        assertTrue(matchSamples(List.of(List.of(remoteDoc1Node1), List.of(remoteDoc1Node2)), 2, 1).isEmpty());
        // Distinct doc on the relocated node still matches
        assertEquals(
            List.of(List.of(doc1Node1, doc2Node2)),
            matchSamples(List.of(List.of(doc1Node1), List.of(doc1Node2, doc2Node2)), 2, 1)
        );
    }

    public void testMatchSamplesSameIdAcrossDifferentShardsIndicesOrClusters() {
        ShardId shard0 = new ShardId("logs", "index-uuid-1", 0);
        ShardId shard1 = new ShardId("logs", "index-uuid-1", 1);
        ShardId otherUuidShard0 = new ShardId("logs", "index-uuid-2", 0);
        ShardId otherIndexShard0 = new ShardId("other-logs", "index-uuid-3", 0);

        SearchHit hitShard0 = searchHit(1, "doc1", new SearchShardTarget("node1", shard0, null));
        SearchHit hitShard1 = searchHit(1, "doc1", new SearchShardTarget("node1", shard1, null));
        assertEquals(List.of(List.of(hitShard0, hitShard1)), matchSamples(List.of(List.of(hitShard0), List.of(hitShard1)), 2, 1));

        SearchHit hitOtherUuid = searchHit(1, "doc1", new SearchShardTarget("node1", otherUuidShard0, null));
        assertEquals(List.of(List.of(hitShard0, hitOtherUuid)), matchSamples(List.of(List.of(hitShard0), List.of(hitOtherUuid)), 2, 1));

        SearchHit hitOtherIndex = searchHit(1, "doc1", new SearchShardTarget("node1", otherIndexShard0, null));
        assertEquals(List.of(List.of(hitShard0, hitOtherIndex)), matchSamples(List.of(List.of(hitShard0), List.of(hitOtherIndex)), 2, 1));

        SearchHit hitRemote1 = searchHit(1, "doc1", new SearchShardTarget("node1", shard0, "remote1"));
        SearchHit hitRemote2 = searchHit(1, "doc1", new SearchShardTarget("node1", shard0, "remote2"));
        assertEquals(List.of(List.of(hitShard0, hitRemote1)), matchSamples(List.of(List.of(hitShard0), List.of(hitRemote1)), 2, 1));
        assertEquals(List.of(List.of(hitRemote1, hitRemote2)), matchSamples(List.of(List.of(hitRemote1), List.of(hitRemote2)), 2, 1));
    }

    public void testMatchSamplesSameDocWithDifferentMetadataOrNestedIdentity() {
        ShardId shard = new ShardId("logs", "index-uuid-1", 0);
        SearchHit hitV1 = searchHit(1, "doc1", new SearchShardTarget("node1", shard, null));
        hitV1.version(1L);
        hitV1.score(0.5f);
        SearchHit hitV2 = searchHit(1, "doc1", new SearchShardTarget("node2", shard, null));
        hitV2.version(2L);
        hitV2.score(1.5f);
        assertTrue(matchSamples(List.of(List.of(hitV1), List.of(hitV2)), 2, 1).isEmpty());

        SearchHit nested0Node1 = searchHit(
            1,
            "doc1",
            new SearchHit.NestedIdentity("items", 0, null),
            new SearchShardTarget("node1", shard, null)
        );
        SearchHit nested0Node2 = searchHit(
            1,
            "doc1",
            new SearchHit.NestedIdentity("items", 0, null),
            new SearchShardTarget("node2", shard, null)
        );
        SearchHit nested1Node2 = searchHit(
            1,
            "doc1",
            new SearchHit.NestedIdentity("items", 1, null),
            new SearchShardTarget("node2", shard, null)
        );
        assertTrue(matchSamples(List.of(List.of(nested0Node1), List.of(nested0Node2)), 2, 1).isEmpty());
        assertEquals(
            List.of(List.of(nested0Node1, nested1Node2)),
            matchSamples(List.of(List.of(nested0Node1), List.of(nested1Node2)), 2, 1)
        );
    }

    public void testMatchSamplesMixedShardedAndUnshardedHits() {
        ShardId shard = new ShardId("logs", "index-uuid-1", 0);
        SearchHit unsharded = searchHit(1, "doc1", null);
        SearchHit sharded = searchHit(1, "doc1", new SearchShardTarget("node1", shard, null));
        assertEquals(List.of(List.of(unsharded, sharded)), matchSamples(List.of(List.of(unsharded), List.of(sharded)), 2, 1));
    }

    private SearchHit searchHit(int docId, String id, SearchShardTarget shard) {
        return searchHit(docId, id, null, shard);
    }

    private SearchHit searchHit(int docId, String id, SearchHit.NestedIdentity nestedIdentity, SearchShardTarget shard) {
        SearchHit hit = new SearchHit(docId, id, nestedIdentity);
        hit.shard(shard);
        pooledHitsToRelease.add(hit);
        return hit;
    }

    private List<SearchHit> asSearchHitsList(Integer... docIds) {
        if (docIds == null || docIds.length == 0) {
            return emptyList();
        }
        List<SearchHit> searchHits = new ArrayList<>(docIds.length);
        for (Integer docId : docIds) {
            SearchHit h = new SearchHit(docId, docId.toString());
            pooledHitsToRelease.add(h);
            searchHits.add(h);
        }

        return searchHits;
    }
}
