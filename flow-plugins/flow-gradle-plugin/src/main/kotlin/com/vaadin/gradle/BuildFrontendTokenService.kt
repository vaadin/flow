/**
 *    Copyright (C) 2000-2026 Vaadin Ltd
 *
 *    This program is available under Vaadin Commercial License and Service Terms.
 *
 *    See <https://vaadin.com/commercial-license-and-service-terms> for the full
 *    license.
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
package com.vaadin.flow.gradle

import java.io.File
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

/**
 * A shared build service that manages the `flow-build-info.json` token
 * file lifecycle during production builds.
 *
 * [ensureToken] restores the production token from a cached copy when
 * the original has been deleted by a previous build's [close] call.
 * This is called from jar/war `doFirst` so the token is available for
 * packaging even when `vaadinBuildFrontend` is UP_TO_DATE.
 *
 * [close] is called by Gradle after all tasks that declared
 * `usesService` have completed (including jar/war). It deletes the
 * token so IDE runs default to development mode.
 *
 * The cached copy in the build directory
 * ([VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE]) is written by the
 * task action after a successful production build and persists across
 * builds for restore purposes.
 */
internal abstract class BuildFrontendTokenService
    : BuildService<BuildFrontendTokenService.Parameters>, AutoCloseable {

    interface Parameters : BuildServiceParameters {
        /**
         * Absolute path to the production token file, written under the
         * servlet resource output directory (by default
         * `build/vaadin-build-frontend/META-INF/VAADIN/config/`).
         */
        fun getTokenFilePath(): Property<String>
        /** Absolute path to the cached copy in build/. */
        fun getCachedTokenFilePath(): Property<String>
    }

    /**
     * Restores the production token file from the cached copy if the
     * original has been deleted (e.g. by a previous build's [close]).
     */
    fun ensureToken() {
        val tokenFile = File(parameters.getTokenFilePath().get())
        val cachedFile = File(parameters.getCachedTokenFilePath().get())
        if (!tokenFile.exists() && cachedFile.exists()) {
            tokenFile.parentFile.mkdirs()
            cachedFile.copyTo(tokenFile, overwrite = true)
        }
    }

    /**
     * Called by Gradle after all tasks that declared `usesService` for
     * this service have completed (including jar/war packaging tasks).
     * Deletes the production token so IDE runs default to development
     * mode.
     */
    override fun close() {
        val tokenFile = File(parameters.getTokenFilePath().get())
        if (tokenFile.exists()) {
            tokenFile.delete()
        }
    }
}
