package app.qinfiles.prism

import android.content.Context
import java.util.UUID

/** Plain calls for the Java screens, so they need not deal with Kotlin's defaults and lambdas. */
object Bridge {
    fun interface Progress {
        fun at(fraction: Double)
    }

    @JvmStatic
    fun init(context: Context) {
        globalClass.context = context.applicationContext
    }

    @JvmStatic
    fun connections(context: Context): List<NetworkConnectionModel> =
        NetworkConnectionsService.getConnections(context)

    /** [type] is one of FTP, SFTP, LAN/SMB, WebDav. Keeps [id] when editing a saved one. */
    @JvmStatic
    fun save(context: Context, id: String?, type: String, host: String, port: Int, user: String,
             password: String, path: String, https: Boolean) {
        val auth = if (user.isEmpty()) (if (type == "LAN/SMB") "GUEST" else "ANONYMOUS") else "PASSWORD"
        NetworkConnectionsService.saveConnection(
            context, NetworkConnectionModel(
                id = id ?: UUID.randomUUID().toString(), name = "$type  $host", type = type, host = host,
                port = port, username = user, password = password, rootPath = path.ifBlank { "/" },
                protocol = if (https) "https" else "http", authMethod = auth
            )
        )
    }

    @JvmStatic
    fun forget(context: Context, id: String) = NetworkConnectionsService.deleteConnection(context, id)

    @JvmStatic
    fun client(context: Context, c: NetworkConnectionModel): RemoteClient {
        init(context)
        return when (c.type) {
            "FTP" -> FtpRemoteClient(c)
            "SFTP" -> SftpRemoteClient(c)
            "WebDav" -> WebDavRemoteClient(c)
            else -> LanRemoteClient(context.applicationContext, c)
        }
    }

    @JvmStatic
    fun download(client: RemoteClient, remote: String, local: String, progress: Progress) =
        client.downloadFile(remote, local) { progress.at(it) }

    @JvmStatic
    fun upload(client: RemoteClient, local: String, remote: String, progress: Progress) =
        client.uploadFile(local, remote) { progress.at(it) }

    @JvmStatic
    fun ftpStart(port: Int, home: String, user: String, password: String, changed: Runnable) {
        FtpServer.configure(port, home, user, password, password.isEmpty())
        FtpServer.start { changed.run() }
    }

    @JvmStatic
    fun ftpStop(changed: Runnable) = FtpServer.stop { changed.run() }

    @JvmStatic
    fun webStart(context: Context, root: String, changed: Runnable) =
        WebSharingServer.start(context.applicationContext, root) { changed.run() }

    @JvmStatic
    fun webStop(changed: Runnable) = WebSharingServer.stop { changed.run() }
}
