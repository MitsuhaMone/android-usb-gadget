/**
 * Authorizer
 *
 * Copyright 2016 by Tjado Mäcke <tjado></tjado>@maecke.de>
 * Licensed under GNU General Public License 3.0.
 *
 * @license GPL-3.0 <https:></https:>//opensource.org/licenses/GPL-3.0>
 */
package net.tjado.usbgadget

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.*

data class RootResult(val success: Boolean, val output: String?, val error: String = "")

object ExecuteAsRootUtil {
    private val SU_CANDIDATES = arrayOf(
        "/data/adb/ap/bin/su",
        "/data/adb/ksu/bin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/vendor/bin/su",
        "/su/bin/su"
    )

    fun startSuProcess(extraCommand: String? = null): Process {
        val suBin = SU_CANDIDATES.firstOrNull { File(it).exists() }
        if (suBin != null) {
            return try {
                if (extraCommand != null) {
                    ProcessBuilder(suBin, "-c", extraCommand).start()
                } else {
                    ProcessBuilder(suBin).start()
                }
            } catch (_: IOException) {
                startViaShell(extraCommand)
            }
        }
        return startViaShell(extraCommand)
    }

    private fun startViaShell(extraCommand: String?): Process {
        val envPath = "PATH=\"\$PATH:/data/adb/ap/bin:/data/adb/ksu/bin:/sbin:/debug_ramdisk:/system/bin:/system/xbin\""
        return if (extraCommand != null) {
            val escaped = extraCommand.replace("'", "'\\''")
            ProcessBuilder("/system/bin/sh", "-c", "$envPath exec su -c '$escaped'").start()
        } else {
            ProcessBuilder("/system/bin/sh", "-c", "$envPath exec su").start()
        }
    }

    fun canRunRootCommands(): Boolean {
        var retval = false
        try {
            val suProcess = startSuProcess()
            val os = DataOutputStream(suProcess.outputStream)
            val osRes = DataInputStream(suProcess.inputStream)

            os.writeBytes("id\n")
            os.flush()
            val currUid = osRes.readLine()
            val exitSu: Boolean

            if (null == currUid) {
                retval = false
                exitSu = false
                Log.d("ROOT", "Can't get root access or denied by user")
            } else if (currUid.contains("uid=0")) {
                retval = true
                exitSu = true
                Log.d("ROOT", "Root access granted")
            } else {
                retval = false
                exitSu = true
                Log.d("ROOT", "Root access rejected: $currUid")
            }

            if (exitSu) {
                os.writeBytes("\nexit\n")
                os.flush()
            }
        } catch (e: Exception) {
            retval = false
            Log.d("ROOT", "Root access rejected [" + e.javaClass.name + "] : " + e.message)
        }

        return retval
    }

    fun execute(command: String): RootResult {
        return execute(arrayOf(command))
    }

    fun execute(commands: Array<String>?): RootResult {
        var retval = false
        var output: String? = null
        var error = ""

        try {
            if (commands != null && commands.isNotEmpty()) {
                val suProcess = startSuProcess()
                val stdin = DataOutputStream(suProcess.outputStream)
                val stdout = suProcess.inputStream
                val stderr = suProcess.errorStream
                for (cmd in commands) {
                    Log.d("ROOT", String.format("Execute command: %s", cmd))
                    stdin.writeBytes(cmd)
                    stdin.flush()
                }
                stdin.writeBytes("\nexit\n")
                stdin.flush()
                stdin.close()
                val sbOut = StringBuffer()
                val scanner = Scanner(stdout)
                while (scanner.hasNext()) {
                    sbOut.append(scanner.nextLine())
                    sbOut.append(System.lineSeparator())
                }
                val sbErr = StringBuffer()
                val scannerErr = Scanner(stderr)
                while (scannerErr.hasNext()) {
                    sbErr.append(scannerErr.nextLine())
                    if (scannerErr.hasNext()) sbErr.append(System.lineSeparator())
                }
                output = sbOut.toString()
                Log.d("ROOT (stdout)", output)
                error = sbErr.toString()
                Log.d("ROOT (stderr)", error)
                retval = error != "Permission denied"
            }
        } catch (ex: IOException) {
            Log.w("ROOT", "Can't get root access", ex)
        } catch (ex: SecurityException) {
            Log.w("ROOT", "Can't get root access", ex)
        } catch (ex: Exception) {
            Log.w("ROOT", "Error executing internal operation", ex)
        }

        return RootResult(retval, output, error)
    }
}