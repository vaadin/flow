/**
 * Copyright (C) 2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See {@literal <https://vaadin.com/commercial-license-and-service-terms>}  for the full
 * license.
 */

import {html} from '@polymer/polymer/lib/utils/html-tag.js';

const styleContainer = html`
    <dom-module id="themed-component-style" theme-for="themed-component">
        <template>
            <style>
                [part="content"] {
                    color: rgba(255, 0, 0, 1);
                }
            </style>
        </template>
    </dom-module>
`;

document.head.appendChild(styleContainer.content);
