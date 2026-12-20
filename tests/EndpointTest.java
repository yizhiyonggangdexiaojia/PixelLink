package local.pixellink;

public class EndpointTest {
    public static void main(String[] args){
        String[][] valid={{"192.0.2.10:9123","192.0.2.10:9123"},{"192.0.2.10","192.0.2.10"},{" DEVICE.local:8766 ","device.local"},
                {"my-server.local:443","my-server.local:443"},{"[::1]:9123","[::1]:9123"}};
        for(String[] row:valid)if(!Endpoint.parse(row[0]).toString().equals(row[1]))throw new AssertionError(row[0]);
        for(String s:new String[]{"","a:0","a:65536","a:-1","a:","192.168.0.999","127.1","a/b","a#b","a?b","a@b","https://server","-bad.local","x;id"}){
            try{Endpoint.parse(s);throw new AssertionError(s);}catch(IllegalArgumentException expected){}
        }
        System.out.println("PASS server address validation");
    }
}
