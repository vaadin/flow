Vaadin Flow
======
*[Vaadin Flow](https://vaadin.com/flow) is the Java framework of Vaadin Platform for building modern websites that look great, perform well and make you and your users happy.*

**For instructions about developing web applications with Vaadin Flow**, please refer to [the documentation](https://vaadin.com/docs/latest/flow).

**To contribute, first refer to [Contribution Guide](/CONTRIBUTING.md) for general instructions and requirements for contributing code to Flow.**

**For issues related to [Hilla](https://hilla.dev/), please refer to the https://github.com/vaadin/hilla repository.**

Ask questions about Vaadin Flow in our [forum](https://vaadin.com/forum/c/flow/8).

Since [Vaadin platform 23.0](https://github.com/vaadin/platform), Flow major and minor versions are aligned with Vaadin versions:

| Branch | [Vaadin Version](https://github.com/vaadin/platform/releases) | Status                  | [Flow Version](https://github.com/vaadin/flow/releases) | Java | Node.js | Servlet / Jakarta EE | Spring Boot |
|--------|---------------------------------------------------------------|-------------------------|---------------------------------------------------------|------|---------|----------------------|-------------|
| 2.13   | 14.14                                                         | LATEST 14 release       | 2.13                                                    | 8+   | 20+     | Servlet 3            | 2           |
| 23.6   | 23.6                                                          | LATEST 23 release       | 23.6                                                    | 11+  | 20+     | Servlet 3            | 2           |
| 24.4   | 24.4                                                          | commercially supported  | 24.4                                                    | 17+  | 20+     | Jakarta EE 10        | 3           |
| 24.7   | 24.7                                                          | commercially supported  | 24.7                                                    | 17+  | 20+     | Jakarta EE 10        | 3           |
| 24.9   | 24.9                                                          | commercially supported  | 24.9                                                    | 17+  | 20+     | Jakarta EE 10        | 3           |
| 24.10  | 24.10                                                         | LATEST 24 minor release | 24.10                                                   | 17+  | 20+     | Jakarta EE 10        | 3           |
| 25.1   | 25.1                                                          | commercially supported  | 25.1                                                    | 21+  | 24      | Jakarta EE 11        | 4           |
| 25.2   | 25.2                                                          | commercially supported  | 25.2                                                    | 21+  | 24      | Jakarta EE 11        | 4           |
| 25.3   | 25.3                                                          | LATEST release          | 25.3                                                    | 21+  | 24–26   | Jakarta EE 11        | 4           |
| 25.4   | 25.4                                                          | pre-release             | 25.4                                                    | 21+  | 26      | Jakarta EE 11        | 4           |
| main   | 25.5                                                          | in development          | 25.5                                                    | 21+  | 26      | Jakarta EE 10+ ¹     | 4           |

¹ Applications that use Spring Boot 4 need Jakarta EE 11 (Servlet 6.1), which Spring Framework 7 requires. The Jakarta EE 10 baseline applies to plain servlet and CDI deployments.
