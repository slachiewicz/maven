/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.compat;

import javax.inject.Inject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.apache.maven.artifact.installer.ArtifactInstaller;
import org.apache.maven.repository.legacy.WagonManager;
import org.apache.maven.repository.legacy.resolver.LegacyArtifactCollector;
import org.apache.maven.repository.legacy.resolver.conflict.ConflictResolver;
import org.codehaus.plexus.ContainerConfiguration;
import org.codehaus.plexus.DefaultContainerConfiguration;
import org.codehaus.plexus.DefaultPlexusContainer;
import org.codehaus.plexus.PlexusConstants;
import org.codehaus.plexus.PlexusContainer;
import org.codehaus.plexus.testing.PlexusTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that every role and hint maven-compat offered when its components were declared with Plexus
 * annotations is still offered by the same implementation class and with the same instantiation strategy.
 * The expected data, {@code components.txt}, is the former generated {@code META-INF/plexus/components.xml}.
 */
@PlexusTest
class CompatComponentParityTest {

    private static final String DEFAULT = "default";

    @Inject
    private PlexusContainer container;

    /** Injected by role only, so a second candidate for this role would change which one is picked. */
    @Inject
    private WagonManager legacyWagonManager;

    private static List<String[]> baseline() throws IOException {
        List<String[]> lines = new ArrayList<>();
        try (InputStream in =
                CompatComponentParityTest.class.getResourceAsStream("/org/apache/maven/compat/components.txt")) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!line.isEmpty() && !line.startsWith("#")) {
                    lines.add(line.split("\\|"));
                }
            }
        }
        return lines;
    }

    @Test
    void everyFormerComponentIsStillOffered() throws Exception {
        List<String[]> baseline = baseline();
        assertEquals(34, baseline.size());

        List<Executable> checks = new ArrayList<>();
        for (String[] c : baseline) {
            String role = c[0];
            String hint = c[1];
            String impl = c[2];
            boolean perLookup = "per-lookup".equals(c[3]);
            checks.add(() -> {
                Class<?> roleClass = Class.forName(role);
                Object byRoleAndHint = container.lookup(roleClass, hint);
                assertEquals(impl, byRoleAndHint.getClass().getName(), role + " hint " + hint);
                Object byStringRole = container.lookup(role, hint);
                assertEquals(impl, byStringRole.getClass().getName(), role + " hint " + hint + " by string role");
                if (DEFAULT.equals(hint)) {
                    assertEquals(impl, container.lookup(roleClass).getClass().getName(), role + " without hint");
                    assertEquals(
                            impl, container.lookup(role).getClass().getName(), role + " without hint by string role");
                }
                if (perLookup) {
                    assertNotSame(byRoleAndHint, container.lookup(roleClass, hint), role + " is per-lookup");
                } else {
                    assertSame(byRoleAndHint, container.lookup(roleClass, hint), role + " is a singleton");
                }
            });
        }
        assertAll(checks);
    }

    @Test
    void subInterfaceComponentsAreNotCandidatesForTheirParentRole() throws Exception {
        // artifact.manager.DefaultWagonManager implements a sub-interface of the legacy WagonManager
        Map<String, WagonManager> wagonManagers = container.lookupMap(WagonManager.class);
        assertEquals(
                Collections.singleton(DEFAULT),
                wagonManagers.keySet(),
                "legacy WagonManager hints: " + wagonManagers.keySet());
        assertEquals(
                "org.apache.maven.repository.legacy.DefaultWagonManager",
                wagonManagers.get(DEFAULT).getClass().getName());
        assertEquals(
                "org.apache.maven.repository.legacy.DefaultWagonManager",
                legacyWagonManager.getClass().getName());

        // artifact.resolver.DefaultArtifactCollector implements a sub-interface of LegacyArtifactCollector
        Map<String, LegacyArtifactCollector> collectors = container.lookupMap(LegacyArtifactCollector.class);
        assertEquals(Collections.singleton(DEFAULT), collectors.keySet());
        assertEquals(
                "org.apache.maven.repository.legacy.resolver.DefaultLegacyArtifactCollector",
                collectors.get(DEFAULT).getClass().getName());
    }

    @Test
    void conflictResolverHints() throws Exception {
        String pkg = "org.apache.maven.repository.legacy.resolver.conflict.";
        Map<String, ConflictResolver> resolvers = container.lookupMap(ConflictResolver.class);
        assertEquals(
                new HashSet<>(Arrays.asList(DEFAULT, "nearest", "farthest", "newest", "oldest")), resolvers.keySet());
        assertEquals(
                pkg + "DefaultConflictResolver",
                resolvers.get(DEFAULT).getClass().getName());
        assertEquals(
                pkg + "NearestConflictResolver",
                resolvers.get("nearest").getClass().getName());
        assertEquals(
                pkg + "FarthestConflictResolver",
                resolvers.get("farthest").getClass().getName());
        assertEquals(
                pkg + "NewestConflictResolver",
                resolvers.get("newest").getClass().getName());
        assertEquals(
                pkg + "OldestConflictResolver",
                resolvers.get("oldest").getClass().getName());
        assertEquals(
                pkg + "NearestConflictResolver",
                container.lookup(ConflictResolver.ROLE, "nearest").getClass().getName());
    }

    @Test
    void containerWithoutIndexScanningDoesNotSeeCompatComponents() throws Exception {
        ContainerConfiguration plain = new DefaultContainerConfiguration().setName("plain");
        PlexusContainer plainContainer = new DefaultPlexusContainer(plain);
        try {
            assertFalse(plainContainer.hasComponent(ArtifactInstaller.class));
        } finally {
            plainContainer.dispose();
        }

        ContainerConfiguration scanning = new DefaultContainerConfiguration()
                .setName("scanning")
                .setClassPathScanning(PlexusConstants.SCANNING_INDEX)
                .setAutoWiring(true);
        PlexusContainer scanningContainer = new DefaultPlexusContainer(scanning);
        try {
            assertTrue(scanningContainer.hasComponent(ArtifactInstaller.class));
        } finally {
            scanningContainer.dispose();
        }
    }
}
