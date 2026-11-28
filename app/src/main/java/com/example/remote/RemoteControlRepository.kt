package com.example.remote

import android.content.Context
import android.os.Build
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class RemoteControlRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val COLLECTION_REMOTE_ROOMS = "remote_rooms"
        const val MAX_IMAGE_BASE64_LENGTH = 500_000
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val CODE_LENGTH = 6
        private val ROOM_CODE_REGEX = Regex("^[A-Z0-9]{6,12}$")

        fun normalizeRoomCode(raw: String): String =
            raw.trim().uppercase().replace("-", "").replace(" ", "")

        fun currentDeviceDisplayName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            val combined = when {
                model.isBlank() -> "Android Device"
                manufacturer.isBlank() -> model
                model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            }
            return combined.take(80).ifBlank { "Android Device" }
        }
    }

    private val random = SecureRandom()

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google before connecting devices.")
        }
        return uid
    }

    private fun generateRoomCode(): String {
        val sb = StringBuilder(CODE_LENGTH)
        repeat(CODE_LENGTH) {
            sb.append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun observeRoom(roomCode: String): Flow<RemoteRoom?> = flow {
        val uid = requireUserId()
        val code = normalizeRoomCode(roomCode)
        require(ROOM_CODE_REGEX.matches(code)) { "Invalid connection code format." }
        val path = "$COLLECTION_REMOTE_ROOMS/$code"
        emitAll(
            db.collection(COLLECTION_REMOTE_ROOMS)
                .document(code)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        snapshot.toObject(
                            RemoteRoom::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createAdminRoom(
        adminDeviceName: String = currentDeviceDisplayName()
    ): Result<String> {
        var docPath = COLLECTION_REMOTE_ROOMS
        return try {
            val uid = requireUserId()
            val safeName = adminDeviceName.trim().take(80).ifBlank { "Admin Device" }

            var selectedCode = generateRoomCode()
            repeat(5) {
                val candidate = generateRoomCode()
                docPath = "$COLLECTION_REMOTE_ROOMS/$candidate"
                val existing = runCatching {
                    db.collection(COLLECTION_REMOTE_ROOMS).document(candidate).get().await()
                }.getOrNull()
                if (existing == null || !existing.exists()) {
                    selectedCode = candidate
                    return@repeat
                }
            }

            docPath = "$COLLECTION_REMOTE_ROOMS/$selectedCode"
            val payload = mapOf(
                "adminUid" to uid,
                "adminDeviceName" to safeName,
                "receiverUid" to "",
                "receiverDeviceName" to "",
                "status" to RemoteRoom.STATUS_WAITING,
                "overlayActive" to false,
                "imageBase64" to "",
                "imageVersion" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection(COLLECTION_REMOTE_ROOMS)
                .document(selectedCode)
                .set(payload)
                .await()
            Result.success(selectedCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinRoomAsReceiver(
        rawCode: String,
        receiverDeviceName: String = currentDeviceDisplayName()
    ): Result<String> {
        val code = normalizeRoomCode(rawCode)
        val docPath = "$COLLECTION_REMOTE_ROOMS/$code"
        return try {
            val uid = requireUserId()
            require(ROOM_CODE_REGEX.matches(code)) {
                "Enter a valid 6-character connection code (letters & numbers)."
            }
            val safeName = receiverDeviceName.trim().take(80).ifBlank { "Receiver Device" }
            val docRef = db.collection(COLLECTION_REMOTE_ROOMS).document(code)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                return Result.failure(
                    IllegalArgumentException("No device session found for code $code. Check the code on the Admin phone.")
                )
            }

            val room = snapshot.toObject(
                RemoteRoom::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalStateException("Could not read room details."))

            when {
                room.isDisconnected -> {
                    return Result.failure(
                        IllegalStateException("This session has already logged out. Ask Admin to generate a new code.")
                    )
                }
                room.isConnected && room.receiverUid == uid -> {
                    // Already paired with this exact account; reconnect cleanly
                    return Result.success(code)
                }
                room.isConnected -> {
                    return Result.failure(
                        IllegalStateException("This code is already connected to another Receiver device.")
                    )
                }
                room.isWaiting && room.receiverUid.isBlank() -> {
                    docRef.update(
                        mapOf(
                            "receiverUid" to uid,
                            "receiverDeviceName" to safeName,
                            "status" to RemoteRoom.STATUS_CONNECTED,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    return Result.success(code)
                }
                else -> {
                    return Result.failure(IllegalStateException("Unable to join session $code."))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun uploadAdminImage(
        roomCode: String,
        imageBase64: String,
        nextVersion: Long,
        keepOverlayActive: Boolean
    ): Result<Unit> {
        val code = normalizeRoomCode(roomCode)
        val docPath = "$COLLECTION_REMOTE_ROOMS/$code"
        return try {
            requireUserId()
            require(ROOM_CODE_REGEX.matches(code)) { "Invalid connection code." }
            require(imageBase64.isNotBlank() && imageBase64.length <= MAX_IMAGE_BASE64_LENGTH) {
                "Compressed image exceeds Firestore size limit."
            }
            require(nextVersion > 0L) { "Image version must increase." }

            db.collection(COLLECTION_REMOTE_ROOMS)
                .document(code)
                .update(
                    mapOf(
                        "imageBase64" to imageBase64,
                        "imageVersion" to nextVersion,
                        "overlayActive" to keepOverlayActive,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setOverlayActive(
        roomCode: String,
        active: Boolean
    ): Result<Unit> {
        val code = normalizeRoomCode(roomCode)
        val docPath = "$COLLECTION_REMOTE_ROOMS/$code"
        return try {
            requireUserId()
            require(ROOM_CODE_REGEX.matches(code)) { "Invalid connection code." }

            db.collection(COLLECTION_REMOTE_ROOMS)
                .document(code)
                .update(
                    mapOf(
                        "overlayActive" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun disconnectRoom(roomCode: String): Result<Unit> {
        val code = normalizeRoomCode(roomCode)
        val docPath = "$COLLECTION_REMOTE_ROOMS/$code"
        return try {
            requireUserId()
            if (!ROOM_CODE_REGEX.matches(code)) return Result.success(Unit)

            db.collection(COLLECTION_REMOTE_ROOMS)
                .document(code)
                .update(
                    mapOf(
                        "status" to RemoteRoom.STATUS_DISCONNECTED,
                        "overlayActive" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
