package ru.glashiii.verdensvogter.backup

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(proxyBeanMethods = false)
class BackupApplication

fun main(args: Array<String>) {
    runApplication<BackupApplication>(*args)
}
