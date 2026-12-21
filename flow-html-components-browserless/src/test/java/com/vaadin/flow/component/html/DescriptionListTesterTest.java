/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.component.html;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ViewPackages
class DescriptionListTesterTest extends AbstractHtmlTesterTest {

    @Test
    void getTermsAndDescriptions_returnsMatchingChildren() {
        DescriptionList.Term firstTerm = new DescriptionList.Term("Term 1");
        DescriptionList.Description firstDescription = new DescriptionList.Description(
                "Description 1");
        DescriptionList.Term secondTerm = new DescriptionList.Term("Term 2");
        DescriptionList.Description secondDescription = new DescriptionList.Description(
                "Description 2");
        DescriptionList list = new DescriptionList();
        list.add(firstTerm, firstDescription, secondTerm, secondDescription,
                new Span("neither"));
        UI.getCurrent().add(list);
        DescriptionListTester tester = new DescriptionListTester(list);

        assertEquals(List.of(firstTerm, secondTerm), tester.getTerms());
        assertEquals(List.of(firstDescription, secondDescription),
                tester.getDescriptions());
    }
}
