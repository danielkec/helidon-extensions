# io.<wbr>helidon.<wbr>extensions.<wbr>langchain4j.<wbr>McpClient<wbr>Config

## Description

Configuration for LangChain4j MCP (Model Context Protocol) clients

## Configuration options


<table>
<thead>
<tr>
<th>Key</th>
<th>Type</th>
<th>Description</th>
</tr>
</thead>
<tbody>
<tr>
<td>
<code>auto-<wbr>health-<wbr>check</code>
</td>
<td>
<code>Boolean</code>
</td>
<td>Enable periodic health checks and reconnect on failure. Defaults to true.</td>
</tr>
<tr>
<td>
<code>web-<wbr>client</code>
</td>
<td>
<code>WebClientConfig</code>
</td>
<td>Native Helidon WebClient configuration, including services, TLS and timeouts. Defaults to a 60-second connect timeout, the WebClient read timeout (30 seconds in Helidon 27.0.0) and no redirects. Set <code>web-client.read-timeout</code> to a longer positive duration for streams with longer pauses between reads. The factory owns the WebClient created from this configuration.</td>
</tr>
<tr>
<td>
<code>ping-<wbr>timeout</code>
</td>
<td>
<code>Duration</code>
</td>
<td>The timeout to apply when waiting for a ping response. Defaults to 10 seconds.</td>
</tr>
<tr>
<td>
<code>client-<wbr>version</code>
</td>
<td>
<code>String</code>
</td>
<td>Sets the version string that the client will use to identify itself to the MCP server in the initialization message. Defaults to 1.0.</td>
</tr>
<tr>
<td>
<code>protocol-<wbr>version</code>
</td>
<td>
<code>String</code>
</td>
<td>Sets the protocol version that the client will advertise in the initialization message</td>
</tr>
<tr>
<td>
<code>log-<wbr>responses</code>
</td>
<td>
<code>Boolean</code>
</td>
<td>Whether to log response traffic. Defaults to false.</td>
</tr>
<tr>
<td>
<code>reconnect-<wbr>interval</code>
</td>
<td>
<code>Duration</code>
</td>
<td>The delay before attempting to reconnect after a failed connection. Defaults to 5 seconds.</td>
</tr>
<tr>
<td>
<code>uri</code>
</td>
<td>
<code>URI</code>
</td>
<td>The URL of the MCP server</td>
</tr>
<tr>
<td>
<code>prompts-<wbr>timeout</code>
</td>
<td>
<code>Duration</code>
</td>
<td>The timeout for prompt-related operations (listing prompts as well as rendering the contents of a prompt). Defaults to 60 seconds.</td>
</tr>
<tr>
<td>
<code>client-<wbr>name</code>
</td>
<td>
<code>String</code>
</td>
<td>Sets the name that the client will use to identify itself to the MCP server in the initialization message. Defaults to langchain4j.</td>
</tr>
<tr>
<td>
<code>resources-<wbr>timeout</code>
</td>
<td>
<code>Duration</code>
</td>
<td>Sets the timeout for resource-related operations (listing resources as well as reading the contents of a resource). Defaults to 60 seconds.</td>
</tr>
<tr>
<td>
<code>log-<wbr>requests</code>
</td>
<td>
<code>Boolean</code>
</td>
<td>Whether to log request traffic. Defaults to false.</td>
</tr>
<tr>
<td>
<a id="tls"></a>
<a href="io.helidon.common.tls.Tls.md">
<code>tls</code>
</a>
</td>
<td>
<code>Tls</code>
</td>
<td>TLS configuration for the MCP server connection. When enabled, overrides web-client.tls.</td>
</tr>
<tr>
<td>
<code>tool-<wbr>execution-<wbr>timeout-<wbr>error-<wbr>message</code>
</td>
<td>
<code>String</code>
</td>
<td>The error message to return when a tool execution times out. Defaults to "There was a timeout executing the tool".</td>
</tr>
<tr>
<td>
<code>key</code>
</td>
<td>
<code>String</code>
</td>
<td>Sets a unique identifier for the client</td>
</tr>
<tr>
<td>
<code>tool-<wbr>execution-<wbr>timeout</code>
</td>
<td>
<code>Duration</code>
</td>
<td>Sets the timeout for tool execution. Defaults to 60 seconds.</td>
</tr>
<tr>
<td>
<code>initialization-<wbr>timeout</code>
</td>
<td>
<code>Duration</code>
</td>
<td>Sets the timeout for initializing the client. Defaults to 30 seconds.</td>
</tr>
</tbody>
</table>


### Deprecated Options


<table>
<thead>
<tr>
<th>Key</th>
<th>Type</th>
<th>Description</th>
</tr>
</thead>
<tbody>
<tr>
<td>
<code>sse-<wbr>uri</code>
</td>
<td>
<code>URI</code>
</td>
<td>The initial URI where to connect to the server and request an SSE channel</td>
</tr>
</tbody>
</table>


---

See the [manifest](manifest.md) for all available types.
